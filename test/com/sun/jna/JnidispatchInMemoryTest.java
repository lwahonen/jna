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
 * jnidispatch itself loaded from memory, which
 * {@code jna.inmemorylibraries} asks for unless
 * {@code jna.inmemorydispatch} says otherwise. What comes of it depends on
 * the JVM: mapped through {@code System.loadLibraryPointer} where that exists
 * (the in-house JDK), through the in-memory anchor where {@code LoadLibrary}
 * is hooked to understand one, and from a file on any other JVM, where the
 * attempt with the anchor has to fail quietly. Runs in its own VM like every
 * test here, so the property set during class initialisation is in effect
 * before Native initializes.
 */
public class JnidispatchInMemoryTest extends TestCase {

    static {
        System.setProperty("jna.inmemorylibraries", "true");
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

    public void testJnidispatchFromMemoryWhenTheJvmCan() {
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
        // However it got here, it works, and the in-memory loader it carries
        // is what loads everything else
        Memory m = new Memory(8);
        m.setLong(0, 0x1122334455667788L);
        assertEquals(0x1122334455667788L, m.getLong(0));
        if (Platform.isWindows() && Platform.is64Bit()) {
            assertTrue(Native.isInMemoryLibraryLoadingSupported());
        }
    }
}
