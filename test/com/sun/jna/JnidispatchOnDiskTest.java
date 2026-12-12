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
 * {@code jna.inmemorydispatch=false} next to {@code jna.inmemorylibraries}:
 * jnidispatch comes from a file whatever the JVM can do, and still maps the
 * libraries JNA opens from memory itself. Runs in its own VM like every test
 * here, so the properties set during class initialisation are in effect
 * before Native initializes.
 */
public class JnidispatchOnDiskTest extends TestCase {

    static {
        System.setProperty("jna.inmemorylibraries", "true");
        System.setProperty("jna.inmemorydispatch", "false");
    }

    public void testJnidispatchFromAFileAndLibrariesFromMemory() throws Exception {
        // Touching Native loads jnidispatch, with the properties above in effect
        assertTrue(Native.POINTER_SIZE > 0);
        String path = System.getProperty("jnidispatch.path");
        assertNotNull(path);
        assertFalse("jnidispatch was to come from a file: " + path, Native.isInMemoryLibraryFile(new File(path)));

        if (!Native.isInMemoryLibraryLoadingSupported()) {
            return;
        }
        // jnidispatch as the one library that is on every class path JNA is on
        File lib = Native.extractFromResourcePath("/com/sun/jna/" + Platform.RESOURCE_PREFIX + "/jnidispatch.dll",
                                                  Native.class.getClassLoader());
        try {
            assertTrue("Libraries were to come from memory: " + lib, Native.isInMemoryLibraryFile(lib));
        }
        finally {
            Native.deleteLibrary(lib);
        }
    }
}
