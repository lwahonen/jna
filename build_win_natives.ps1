# Build JNA native bits (jnidispatch.dll) for Windows x64 and aarch64.
# (x86 is obsolete: no users, and MemoryModulePP has no x86 configuration.)
# Run from the JNA root directory in PowerShell.
# powershell.exe -noprofile -executionpolicy bypass -file .\build_win_natives.ps1
# Leaves each signed DLL next to its PDB in lib/native/<arch>.jar (and the DLL
# in build/classes), from where "ant jar" packs them into jna.jar without
# rebuilding natives.
#
# Prerequisites:
#   - Visual Studio with C++ build tools (x64, arm64)
#   - Cygwin with: make, automake, libtool, gcc-g++,
#     mingw64-x86_64-gcc-g++, mingw64-x86_64-gcc-core,
#   - Apache Ant
#   - JDK 8 (64-bit)
#   - AzureSignTool (dotnet tool) and azure_key_vault_client_secret, to sign
#     jnidispatch.dll with the EV certificate the way the launcher's native
#     libraries are signed. -NoSign builds without signing.

param(
    [string]$JavaHome = "C:\Program Files\Amazon Corretto\jdk1.8.0_502",
    [string]$AntHome = "C:\ant",
    [string]$CygwinHome = "C:\cygwin64",
    [switch]$NoSign
)

$ErrorActionPreference = "Stop"

# SHA-256 of one entry of an open zip archive
function Get-EntryHash($zip, [string]$name) {
    $entry = $zip.GetEntry($name)
    if (-not $entry) { return $null }
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        $stream = $entry.Open()
        try { [BitConverter]::ToString($sha.ComputeHash($stream)).Replace("-", "") }
        finally { $stream.Dispose() }
    }
    finally { $sha.Dispose() }
}

# Find Visual Studio via vswhere
$vswhere = "${env:ProgramFiles(x86)}\Microsoft Visual Studio\Installer\vswhere.exe"
if (-not (Test-Path $vswhere)) {
    Write-Error "vswhere.exe not found. Is Visual Studio installed?"
    exit 1
}
$vsPath = & $vswhere -latest -property installationPath
$vcvarsall = "$vsPath\VC\Auxiliary\Build\vcvarsall.bat"
if (-not (Test-Path $vcvarsall)) {
    Write-Error "vcvarsall.bat not found at $vcvarsall"
    exit 1
}

Write-Host "Visual Studio: $vsPath"
Write-Host "JAVA_HOME:     $JavaHome"
Write-Host "Ant:           $AntHome"
Write-Host "Cygwin:        $CygwinHome"
Write-Host ""

# Architectures: vcvarsall arg, ant os.prefix
$targets = @(
    @{ Name = "x86_64";  VcArch = "x64";      OsPrefix = "win32-x86-64" },
    @{ Name = "aarch64"; VcArch = "x64_arm64"; OsPrefix = "win32-aarch64" }
)

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path

foreach ($target in $targets) {
    Write-Host "============================================"
    Write-Host "Building $($target.Name) ($($target.OsPrefix))"
    Write-Host "============================================"

    # PATH order matters: cygwin provides make/sh, vcvarsall is called LAST
    # so MSVC tools (cl.exe, link.exe, ml64.exe) take precedence over
    # cygwin's link command.
    $buildCmd = @"
set "JAVA_HOME=$JavaHome"
set "PATH=$AntHome\bin;$CygwinHome\bin;%PATH%"
call "$vcvarsall" $($target.VcArch)
cd /d "$scriptDir"
ant -Dos.prefix=$($target.OsPrefix) native
"@

    $tmpBat = "$env:TEMP\jna_build_$($target.Name).bat"
    $buildCmd | Out-File -FilePath $tmpBat -Encoding ascii
    cmd /c $tmpBat
    $exitCode = $LASTEXITCODE
    Remove-Item $tmpBat -ErrorAction SilentlyContinue

    if ($exitCode -ne 0) {
        Write-Error "Build failed for $($target.Name) with exit code $exitCode"
        exit $exitCode
    }

    $dll = "$scriptDir\build\native-$($target.OsPrefix)\jnidispatch.dll"
    $pdb = [IO.Path]::ChangeExtension($dll, ".pdb")
    $nativesJar = "$scriptDir\lib\native\$($target.OsPrefix).jar"

    # "ant jar" afterwards packs jna.jar from build/classes, where the ant
    # target above copied the DLL, and from the natives jar for anything not
    # already there. ant never puts a PDB in build/classes; one there would
    # shadow the jar's and go stale as soon as the DLL is rebuilt, so drop it.
    $shadowingPdb = "$scriptDir\build\classes\com\sun\jna\$($target.OsPrefix)\jnidispatch.pdb"
    if (Test-Path -LiteralPath $shadowingPdb) {
        Remove-Item -LiteralPath $shadowingPdb -Force
        Write-Host "Removed $shadowingPdb, which would shadow the PDB in $nativesJar"
    }

    if (-not $NoSign) {
        # Sign the DLL where it was built, then put the signed copy where the
        # jars take it from: ant has just written the natives jar with the
        # unsigned DLL and the PDB, and copied the DLL to build/classes. The
        # PDB stays as built: signing appends to the PE and does not touch the
        # debug directory the PDB is matched by.
        if (-not $env:azure_key_vault_client_secret) {
            Write-Error "azure_key_vault_client_secret is not set, so jnidispatch.dll cannot be signed. Set it for this machine (see the launcher's fetch_jdk.ps1) or pass -NoSign."
            exit 1
        }
        AzureSignTool.exe sign -d "Diktamen Desktop" -fd sha384 `
            --azure-key-vault-url https://ev-certificate-keyvault.vault.azure.net/ `
            --azure-key-vault-client-id 14c82c18-142c-4041-9309-785efb809d38 `
            --azure-key-vault-client-secret $env:azure_key_vault_client_secret `
            --azure-key-vault-certificate Globalsign-manua `
            --azure-key-vault-tenant-id 4bbb975b-8874-4ba1-acc1-fc2d3264deac `
            -tr http://timestamp.digicert.com -td sha384 -v $dll
        if ($LASTEXITCODE -ne 0) {
            Write-Error "Signing jnidispatch.dll failed with exit code $LASTEXITCODE"
            exit $LASTEXITCODE
        }
        $sig = Get-AuthenticodeSignature -LiteralPath $dll
        if (-not $sig.SignerCertificate) {
            Write-Error "jnidispatch.dll carries no signature after signing"
            exit 1
        }

        # ZipFile is in System.IO.Compression.FileSystem, ZipArchive and
        # CompressionLevel in System.IO.Compression; Windows PowerShell needs both loaded
        Add-Type -AssemblyName System.IO.Compression
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        $zip = [System.IO.Compression.ZipFile]::Open($nativesJar, [System.IO.Compression.ZipArchiveMode]::Update)
        try {
            $entry = $zip.GetEntry("jnidispatch.dll")
            if ($entry) { $entry.Delete() }
            [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $dll, "jnidispatch.dll", [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
        }
        finally {
            $zip.Dispose()
        }
        foreach ($classesDir in "$scriptDir\build\classes\com\sun\jna\$($target.OsPrefix)",
                                "$scriptDir\build.eclipse\classes\com\sun\jna\$($target.OsPrefix)") {
            if (Test-Path $classesDir) {
                Copy-Item $dll "$classesDir\jnidispatch.dll" -Force
            }
        }

        # The natives jar must now hold the signed DLL next to the PDB the
        # linker made for it; jna.jar gets both from there.
        $dllHash = (Get-FileHash -LiteralPath $dll).Hash
        $pdbHash = (Get-FileHash -LiteralPath $pdb).Hash
        $zip = [System.IO.Compression.ZipFile]::OpenRead($nativesJar)
        try {
            $inJar = Get-EntryHash $zip "jnidispatch.dll"
            $pdbInJar = Get-EntryHash $zip "jnidispatch.pdb"
        }
        finally {
            $zip.Dispose()
        }
        if ($inJar -ne $dllHash -or $pdbInJar -ne $pdbHash) {
            Write-Error "$nativesJar must hold the signed jnidispatch.dll and the jnidispatch.pdb built with it"
            exit 1
        }
        Write-Host "jnidispatch.dll signed by $($sig.SignerCertificate.Subject.Split(',')[0]): $nativesJar holds it with the PDB, build/classes holds the DLL"
    }

    Write-Host ""
    Write-Host "$($target.Name) build succeeded."
    Write-Host ""
}

Write-Host "============================================"
Write-Host "All builds completed successfully."
Write-Host "============================================"
Write-Host ""
Write-Host "Output:"
foreach ($target in $targets) {
    $dll = "$scriptDir\build\native-$($target.OsPrefix)\jnidispatch.dll"
    $pdb = "$scriptDir\build\native-$($target.OsPrefix)\jnidispatch.pdb"
    if (Test-Path $dll) {
        $size = (Get-Item $dll).Length / 1KB
        Write-Host "  $($target.OsPrefix): $dll ($([math]::Round($size, 1)) KB)"
        if (Test-Path $pdb) {
            $pdbSize = (Get-Item $pdb).Length / 1KB
            Write-Host "               PDB: $pdb ($([math]::Round($pdbSize, 1)) KB)"
        }
    } else {
        Write-Host "  $($target.OsPrefix): NOT FOUND"
    }
}
