/*
Copyright Amazon.com, Inc. or its affiliates. All Rights Reserved.
SPDX-License-Identifier: Apache-2.0
*/

package com.amazonaws.services.lambda.runtime.api.client;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class ClasspathLoaderTest {

    @Test
    void testLoadAllClassesWithNoClasspath() throws IOException {
        String originalClasspath = System.getProperty("java.class.path");
        try {
            System.clearProperty("java.class.path");
            ClasspathLoader.main(new String[]{});
        } finally {
            if (originalClasspath != null) {
                System.setProperty("java.class.path", originalClasspath);
            }
        }
    }

    @Test
    void testLoadAllClassesWithEmptyClasspath() {
        String originalClasspath = System.getProperty("java.class.path");
        try {
            System.setProperty("java.class.path", "");
            assertThrows(FileNotFoundException.class, () -> 
                ClasspathLoader.main(new String[]{}));
        } finally {
            if (originalClasspath != null) {
                System.setProperty("java.class.path", originalClasspath);
            }
        }
    }

    @Test
    void testLoadAllClassesWithInvalidPath() {
        String originalClasspath = System.getProperty("java.class.path");
        try {
            System.setProperty("java.class.path", "nonexistent/path");
            assertThrows(FileNotFoundException.class, () -> 
                ClasspathLoader.main(new String[]{}));
        } finally {
            if (originalClasspath != null) {
                System.setProperty("java.class.path", originalClasspath);
            }
        }
    }

    @Test
    void testLoadAllClassesWithValidJar(@TempDir Path tempDir) throws IOException {
        File jarFile = createSimpleJar(tempDir, "test.jar", "TestClass");
        String originalClasspath = System.getProperty("java.class.path");
        try {
            System.setProperty("java.class.path", jarFile.getAbsolutePath());
            ClasspathLoader.main(new String[]{});
        } finally {
            if (originalClasspath != null) {
                System.setProperty("java.class.path", originalClasspath);
            }
        }
    }

    @Test
    void testLoadAllClassesWithDirectory(@TempDir Path tempDir) throws IOException {
        String originalClasspath = System.getProperty("java.class.path");
        try {
            System.setProperty("java.class.path", tempDir.toString());
            ClasspathLoader.main(new String[]{});
        } finally {
            if (originalClasspath != null) {
                System.setProperty("java.class.path", originalClasspath);
            }
        }
    }

    @Test
    void testLoadAllClassesWithMultipleEntries(@TempDir Path tempDir) throws IOException {
        File jarFile1 = createSimpleJar(tempDir, "test1.jar", "TestClass1");
        File jarFile2 = createSimpleJar(tempDir, "test2.jar", "TestClass2");
        
        String originalClasspath = System.getProperty("java.class.path");
        try {
            String newClasspath = jarFile1.getAbsolutePath() + 
                                File.pathSeparator + 
                                jarFile2.getAbsolutePath();
            System.setProperty("java.class.path", newClasspath);
            ClasspathLoader.main(new String[]{});
        } finally {
            if (originalClasspath != null) {
                System.setProperty("java.class.path", originalClasspath);
            }
        }
    }

    @Test
    void testLoadAllClassesWithBlocklistedClass(@TempDir Path tempDir) throws IOException {
        File jarFile = tempDir.resolve("blocklist-test.jar").toFile();
        
        try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(jarFile))) {
            JarEntry blockedEntry = new JarEntry("META-INF/versions/9/module-info.class");
            jos.putNextEntry(blockedEntry);
            jos.write("dummy content".getBytes());
            jos.closeEntry();

            JarEntry normalEntry = new JarEntry("com/test/Normal.class");
            jos.putNextEntry(normalEntry);
            jos.write("dummy content".getBytes());
            jos.closeEntry();
        }

        String originalClasspath = System.getProperty("java.class.path");
        try {
            System.setProperty("java.class.path", jarFile.getAbsolutePath());
            ClasspathLoader.main(new String[]{});
            // The test passes if no exception is thrown and the blocklisted class is skipped
        } finally {
            if (originalClasspath != null) {
                System.setProperty("java.class.path", originalClasspath);
            }
        }
    }

    /**
     * Shaded multi-release jars (e.g. aws-lambda-java-serialization with Jackson 2.18) contain copies of
     * classes under META-INF/versions/N/ whose path does not match the class name in the bytecode.
     * Loading them by a path-derived name throws NoClassDefFoundError ("wrong name") and aborts
     * AppCDS generation. Runs in a separate JVM so the jar is really on the system class loader.
     */
    @Test
    void testSkipsClassesUnderMetaInf(@TempDir Path tempDir) throws Exception {
        String fixturePath = MultiReleaseFixture.class.getName().replace('.', '/') + ".class";
        byte[] fixtureBytes;
        try (InputStream in = ClasspathLoaderTest.class.getClassLoader().getResourceAsStream(fixturePath)) {
            assertNotNull(in);
            fixtureBytes = readAll(in);
        }

        File jarFile = tempDir.resolve("multi-release.jar").toFile();
        try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(jarFile))) {
            jos.putNextEntry(new JarEntry("META-INF/versions/9/module-info.class"));
            jos.write("dummy content".getBytes());
            jos.closeEntry();

            jos.putNextEntry(new JarEntry("META-INF/versions/11/" + fixturePath));
            jos.write(fixtureBytes);
            jos.closeEntry();
        }

        String loaderClasses = Paths.get(ClasspathLoader.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        String java = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
        Process process = new ProcessBuilder(Arrays.asList(
                java, "-cp", loaderClasses + File.pathSeparator + jarFile.getAbsolutePath(),
                ClasspathLoader.class.getName()))
                .redirectErrorStream(true)
                .start();
        String output = new String(readAll(process.getInputStream()));

        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "ClasspathLoader did not finish");
        assertEquals(0, process.exitValue(), output);
        assertFalse(output.contains("META-INF"), output);
    }

    static class MultiReleaseFixture {
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private File createSimpleJar(Path tempDir, String jarName, String className) throws IOException {
        File jarFile = tempDir.resolve(jarName).toFile();
        
        try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(jarFile))) {
            // Add a simple non-class file to make it a valid jar
            JarEntry entry = new JarEntry("com/test/" + className + ".txt");
            jos.putNextEntry(entry);
            jos.write("test content".getBytes());
            jos.closeEntry();
        }
        
        return jarFile;
    }
}
