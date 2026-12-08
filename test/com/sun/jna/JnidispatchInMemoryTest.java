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
 * jnidispatch itself loaded from memory, which takes a JVM with
 * {@code System.loadLibraryPointer} (the in-house JDK). On any other JVM the
 * property is simply not honoured for jnidispatch, which then comes from a
 * file as before. Runs in its own VM like every test here, so the property
 * set during class initialisation is in effect before Native initializes.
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

        if (!jvmLoadsFromMemory()) {
            assertFalse("No System.loadLibraryPointer, so jnidispatch should have come from a file: " + path,
                       Native.isInMemoryLibraryFile(file));
            return;
        }
        assertTrue("jnidispatch should have been mapped from memory, not loaded from " + path,
                   Native.isInMemoryLibraryFile(file));
        assertFalse("Placeholder should be gone once mapped: " + path, file.exists());
        // The in-memory loader it carries is still what loads everything else
        assertTrue(Native.isInMemoryLibraryLoadingSupported());
    }
}
