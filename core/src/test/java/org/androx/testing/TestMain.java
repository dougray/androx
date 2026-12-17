// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.testing;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Finds every class named *Test under the given directory, runs each public
 * no-argument instance method declared on it, and exits 1 if any fail.
 * Usage: java org.androx.testing.TestMain build/test
 */
public final class TestMain {
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args.length > 0 ? args[0] : "build/test");
        int failed = 0;
        int total = 0;
        for (String cls : findTestClasses(root)) {
            Class<?> c = Class.forName(cls);
            for (Method m : c.getDeclaredMethods()) {
                if (!java.lang.reflect.Modifier.isPublic(m.getModifiers()) || m.getParameterCount() != 0) continue;
                total++;
                String name = c.getSimpleName() + "." + m.getName();
                try {
                    m.invoke(c.getDeclaredConstructor().newInstance());
                    System.out.println("PASS " + name);
                } catch (InvocationTargetException e) {
                    failed++;
                    System.out.println("FAIL " + name + ": " + e.getCause());
                }
            }
        }
        System.out.println(total + " tests, " + failed + " failed");
        if (failed > 0 || total == 0) System.exit(1);
    }

    private static List<String> findTestClasses(Path root) throws IOException {
        List<String> out = new ArrayList<>();
        try (Stream<Path> s = Files.walk(root)) {
            s.filter(p -> p.getFileName().toString().endsWith("Test.class")).forEach(p -> {
                String rel = root.relativize(p).toString();
                out.add(rel.substring(0, rel.length() - ".class".length()).replace('/', '.'));
            });
        }
        out.sort(String::compareTo);
        return out;
    }
}
