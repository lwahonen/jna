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

import junit.framework.TestCase;

/**
 * {@code jna.inmemorydispatch} on its own: jnidispatch from memory if the JVM
 * can do that (see {@link JnidispatchInMemoryTest}), while the libraries JNA
 * opens stay on disk, as {@code jna.inmemorylibraries} is not set. Runs in
 * its own VM like every test here, so the property set during class
 * initialisation is in effect before Native initializes.
 */
public class JnidispatchAnchorTest extends TestCase {

    static {
        System.setProperty("jna.inmemorydispatch", "true");
    }

    private static boolean jvmLoadsFromMemory() {
        try {
            System.class.getMethod("loadLibraryPointer", long.class, String.class);
            return true;
        }
        catch(NoSuchMethodException e) {
            return false;
        }
    }

    public void testJnidispatchLoadsWhateverTheJvmCan() {
        // Touching Native loads jnidispatch, with the property above in effect
        assertTrue(Native.POINTER_SIZE > 0);
        String path = System.getProperty("jnidispatch.path");
        assertNotNull(path);
        File file = new File(path);

        if (Native.isInMemoryLibraryFile(file)) {
            assertFalse("Placeholder should be gone once mapped: " + path, file.exists());
        }
        else {
            assertFalse("System.loadLibraryPointer is there, so jnidispatch should not have come from " + path,
                        jvmLoadsFromMemory());
            // Only Windows keeps the file: it cannot delete a library that is
            // loaded, while everywhere else JNA removes it right after the load
            if (Platform.isWindows()) {
                assertTrue("jnidispatch should have come from this file: " + path, file.exists());
            }
        }
    }

    public void testLibrariesStayOnDiskWithoutTheirOwnProperty() throws Exception {
        if (!Platform.isWindows()) {
            return;
        }
        // jnidispatch as the one library that is on every class path JNA is on
        File lib = Native.extractFromResourcePath("/com/sun/jna/" + Platform.RESOURCE_PREFIX + "/jnidispatch.dll",
                                                  Native.class.getClassLoader());
        try {
            assertFalse("Not asked to load libraries from memory: " + lib, Native.isInMemoryLibraryFile(lib));
        }
        finally {
            if (Native.isUnpacked(lib)) {
                Native.deleteLibrary(lib);
            }
        }
    }
}
