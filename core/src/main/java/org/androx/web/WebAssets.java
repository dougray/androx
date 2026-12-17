package org.androx.web;

/** The web pages, as text, so they are tested on the JVM and need no Android asset packaging. */
final class WebAssets {
    private WebAssets() {}

    static final String INDEX_HTML = "<!doctype html><title>Androx</title><script src=\"/app.js\"></script>";
    static final String APP_JS = "";
    static final String STYLE_CSS = "";
}
