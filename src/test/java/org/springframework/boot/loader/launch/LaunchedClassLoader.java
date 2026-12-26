package org.springframework.boot.loader.launch;

import java.net.URL;
import java.net.URLClassLoader;

/** Stands in for the class loader of a packaged Spring Boot application, which java-util knows by name. */
public class LaunchedClassLoader extends URLClassLoader {
    public LaunchedClassLoader(URL[] urls, ClassLoader parent) {
        super(urls, parent);
    }
}
