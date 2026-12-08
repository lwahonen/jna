/* Copyright (c) 2007-20013 Timothy Wall, All Rights Reserved
 *
 * The contents of this file is dual-licensed under 2
 * alternative Open Source/Free licenses: LGPL 2.1 or later and
 * Apache License 2.0. (starting with JNA version 4.0.0).
 *
 * You can freely decide which license you want to apply to
 * the project.
 *
 * You may obtain a copy of the LGPL License at:
 *
 * http://www.gnu.org/licenses/licenses.html
 *
 * A copy is also included in the downloadable source code package
 * containing JNA, in file "LGPL2.1".
 *
 * You may obtain a copy of the Apache License at:
 *
 * http://www.apache.org/licenses/
 *
 * A copy is also included in the downloadable source code package
 * containing JNA, in file "AL2.0".
 */
package com.sun.jna;

import java.io.File;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;

import junit.framework.TestCase;

/**
 * Loading libraries from memory rather than from a file
 * ({@code jna.inmemorylibraries}), which jnidispatch does with MemoryModulePP.
 * Each test class runs in its own VM, so the property set here does not
 * affect the other tests.
 */
public class NativeLibraryInMemoryTest extends TestCase implements Paths {

    private static class TestLoader extends URLClassLoader {
        public TestLoader(File path) throws MalformedURLException {
            super(new URL[] { path.toURI().toURL() }, new CloverLoader());
        }
    }

    public interface Kernel32 extends Library {
        Pointer GetCurrentProcess();
        int GetModuleFileNameW(Pointer hModule, char[] lpFilename, int nSize);
        Pointer GetModuleHandleW(WString name);
        Pointer LoadLibraryW(WString name);
        boolean FreeLibrary(Pointer hModule);
    }

    public interface Psapi extends Library {
        boolean EnumProcessModules(Pointer hProcess, Pointer[] lphModule, int cb, int[] lpcbNeeded);
        int GetModuleFileNameExW(Pointer hProcess, Pointer hModule, char[] lpFilename, int nSize);
    }

    private static final String MODULE_NAME = "testlib-jar.dll";
    private static final String MODULE_PATH = "C:\\MemoryModules\\" + MODULE_NAME;

    /**
     * MemoryModulePP registers an in-memory module in the loader's module
     * lists and in ntdll's name hash table, under the name carried by the
     * anchor: tools see it, GetModuleHandle and LoadLibrary find it, and a
     * second load of the same image is recognised. This is the same fact seen
     * through the module list.
     */
    private static boolean isModuleLoaded(Psapi psapi) {
        Pointer process = Native.load("kernel32", Kernel32.class).GetCurrentProcess();
        Pointer[] modules = new Pointer[1024];
        int[] needed = new int[1];
        if (!psapi.EnumProcessModules(process, modules, modules.length * Native.POINTER_SIZE, needed)) {
            fail("EnumProcessModules failed: " + Native.getLastError());
        }
        for (int i = 0; i < needed[0] / Native.POINTER_SIZE; i++) {
            char[] path = new char[1024];
            psapi.GetModuleFileNameExW(process, modules[i], path, path.length);
            if (MODULE_PATH.equals(Native.toString(path))) {
                return true;
            }
        }
        return false;
    }

    private static String moduleFileName(Psapi psapi, Pointer hModule) {
        Kernel32 kernel32 = Native.load("kernel32", Kernel32.class);
        char[] path = new char[1024];
        return kernel32.GetModuleFileNameW(hModule, path, path.length) == 0 ? null : Native.toString(path);
    }

    private static Psapi psapi() {
        return Native.load("psapi", Psapi.class);
    }

    private static TestLoader loader() throws Exception {
        return new TestLoader(new File(TESTJAR2));
    }

    private static long openInMemory() throws Exception {
        File anchor = Native.extractFromResourcePath("testlib-jar", loader());
        assertTrue("Expected an in-memory placeholder, got " + anchor, Native.isInMemoryLibraryFile(anchor));
        return Native.open(anchor.getAbsolutePath(), -1);
    }

    @Override
    protected void setUp() throws Exception {
        if (!Native.isInMemoryLibraryLoadingSupported()) {
            // Nothing to test without MemoryModulePP in jnidispatch
            return;
        }
        assertFalse("Module left over from an earlier test", isModuleLoaded(psapi()));
        System.setProperty("jna.inmemorylibraries", "true");
    }

    @Override
    protected void tearDown() throws Exception {
        System.clearProperty("jna.inmemorylibraries");
    }

    public void testLoadFromJarInMemory() throws Exception {
        if (!Native.isInMemoryLibraryLoadingSupported()) return;

        NativeLibrary lib = NativeLibrary.getInstance("testlib-jar", loader());
        File placeholder = lib.getFile();
        assertTrue("Library should have been loaded from memory, got " + placeholder,
                   Native.isInMemoryLibraryFile(placeholder));
        assertFalse("Placeholder should be gone once the library is mapped: " + placeholder,
                    placeholder.exists());

        // The image buffer is released right after loading; the module must be
        // a copy that does not depend on it.
        Function callCount = lib.getFunction("callCount");
        assertEquals(1, callCount.invokeInt(new Object[0]));
        assertEquals(2, callCount.invokeInt(new Object[0]));

        Psapi psapi = psapi();
        assertTrue("In-memory module should be in the loader's module lists", isModuleLoaded(psapi));
        // Published by name as well, so the loader's own lookup finds it
        Kernel32 kernel32 = Native.load("kernel32", Kernel32.class);
        Pointer byName = kernel32.GetModuleHandleW(new WString(MODULE_NAME));
        assertNotNull("GetModuleHandle should find the in-memory module by name", byName);
        assertEquals(MODULE_PATH, moduleFileName(psapi, byName));
        lib.close();
        assertFalse("In-memory module should be unloaded when the library is closed", isModuleLoaded(psapi));
        assertNull("An unloaded module should be gone from the name table too",
                   kernel32.GetModuleHandleW(new WString(MODULE_NAME)));
    }

    public void testRegisteredByNameAndReferenceCounted() throws Exception {
        if (!Native.isInMemoryLibraryLoadingSupported()) return;

        Psapi psapi = psapi();
        long first = openInMemory();
        // Registered under the name carried by the anchor: a path of its own
        // rather than the placeholder's
        assertEquals(MODULE_PATH, moduleFileName(psapi, new Pointer(first)));

        // The ordinary loader finds it by that name too, and the entry is pinned:
        // LoadLibrary hands out this module and FreeLibrary leaves it alone, so
        // only the last in-memory load takes it down
        Kernel32 kernel32 = Native.load("kernel32", Kernel32.class);
        Pointer byName = kernel32.LoadLibraryW(new WString(MODULE_NAME));
        assertEquals("LoadLibrary by name should resolve to the in-memory module", first,
                     Pointer.nativeValue(byName));
        assertTrue(kernel32.FreeLibrary(byName));
        assertTrue("FreeLibrary on a name lookup must not unload the module", isModuleLoaded(psapi));

        // The same image again is a second buffer and placeholder, resolved to
        // the already loaded module
        long second = openInMemory();
        assertEquals("Same image should yield the same module", first, second);
        Native.close(second);
        assertTrue("Module should stay loaded while the first load holds a reference",
                   isModuleLoaded(psapi));

        Native.close(first);
        assertFalse("Module should be gone once every load has been released", isModuleLoaded(psapi));
    }

    public void testUnloadFailureReportedForAnchor() throws Exception {
        if (!Native.isInMemoryLibraryLoadingSupported()) return;

        // An anchor whose address holds no image must fail with a message about
        // the in-memory load, not about a file. Readable memory, so that this is
        // about the error path and not about surviving a bad pointer.
        Memory junk = new Memory(64);
        File bogus = new File(System.getProperty("java.io.tmpdir"),
                               "INMEMORYANCHOR_" + Long.toUnsignedString(Pointer.nativeValue(junk)) + ".testlib-jar.dll.txt");
        try {
            Native.open(bogus.getAbsolutePath(), -1);
            fail("Expected the in-memory load to fail");
        } catch (UnsatisfiedLinkError e) {
            assertTrue("Unexpected message: " + e.getMessage(),
                       e.getMessage().contains("Failed to load from memory 'testlib-jar.dll'"));
        }
    }
}
