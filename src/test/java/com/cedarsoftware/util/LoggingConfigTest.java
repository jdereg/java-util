package com.cedarsoftware.util;

import java.io.File;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.ConsoleHandler;
import java.util.logging.Formatter;
import java.util.logging.Handler;
import java.util.logging.LogManager;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class LoggingConfigTest {

    private static String getPattern(Formatter formatter) throws Exception {
        assertTrue(formatter instanceof LoggingConfig.UniformFormatter);
        Field dfField = LoggingConfig.UniformFormatter.class.getDeclaredField("df");
        dfField.setAccessible(true);
        DateFormat df = (DateFormat) dfField.get(formatter);
        return df.toString();
    }

    @Test
    public void testUseUniformFormatter() throws Exception {
        ConsoleHandler handler = new ConsoleHandler();
        System.setProperty("ju.log.dateFormat", "MM/dd");
        try {
            LoggingConfig.useUniformFormatter(handler);
            assertTrue(handler.getFormatter() instanceof LoggingConfig.UniformFormatter);
            assertEquals("MM/dd", getPattern(handler.getFormatter()));
            LoggingConfig.useUniformFormatter(null);  // should not throw
        } finally {
            System.clearProperty("ju.log.dateFormat");
        }
    }

    @Test
    public void testInit() throws Exception {
        Logger root = LogManager.getLogManager().getLogger("");
        Handler[] original = root.getHandlers();
        for (Handler h : original) {
            root.removeHandler(h);
        }
        ConsoleHandler testHandler = new ConsoleHandler();
        root.addHandler(testHandler);

        Field initField = LoggingConfig.class.getDeclaredField("initialized");
        initField.setAccessible(true);
        boolean wasInitialized = initField.getBoolean(null);
        initField.setBoolean(null, false);

        try {
            LoggingConfig.init("MM/dd");
            assertEquals("MM/dd", getPattern(testHandler.getFormatter()));

            LoggingConfig.init("yyyy");
            assertEquals("MM/dd", getPattern(testHandler.getFormatter()));
        } finally {
            root.removeHandler(testHandler);
            for (Handler h : original) {
                root.addHandler(h);
            }
            initField.setBoolean(null, wasInitialized);
        }
    }

    /** The console's format is the application's: no class of java-util changes it as it is started. */
    @Test
    void theLibraryLeavesTheConsoleAlone() throws Exception {
        Logger root = LogManager.getLogManager().getLogger("");
        ConsoleHandler console = new ConsoleHandler();
        Formatter chosen = new SimpleFormatter();
        console.setFormatter(chosen);
        root.addHandler(console);
        URL library = LoggingConfig.class.getProtectionDomain().getCodeSource().getLocation();
        List<String> changed = new ArrayList<>();
        int started = 0;
        // Its own copy, whose static initializers have not run
        try (URLClassLoader copy = new URLClassLoader(new URL[] {library},
                ClassLoader.getSystemClassLoader().getParent());
             Stream<Path> files = Files.walk(Paths.get(library.toURI()))) {
            Path classes = Paths.get(library.toURI());
            for (Path file : files.filter(f -> f.toString().endsWith(".class")).collect(Collectors.toList())) {
                String name = classes.relativize(file).toString().replace(File.separatorChar, '.');
                if (name.startsWith("META-INF") || name.contains("-info")) {
                    continue;
                }
                name = name.substring(0, name.length() - ".class".length());
                try {
                    Class.forName(name, true, copy);
                    started++;
                } catch (LinkageError e) {
                    continue;       // needs a library java-util does not come with
                }
                if (console.getFormatter() != chosen) {
                    changed.add(name);
                    console.setFormatter(chosen);
                    resetInitialized(copy.loadClass(LoggingConfig.class.getName()));
                }
            }
        } finally {
            root.removeHandler(console);
        }
        assertEquals(new ArrayList<>(), changed);
        assertTrue(started > 200, started + " classes started");
    }

    private static void resetInitialized(Class<?> loggingConfig) throws Exception {
        Field initialized = loggingConfig.getDeclaredField("initialized");
        initialized.setAccessible(true);
        initialized.setBoolean(null, false);
    }
}
