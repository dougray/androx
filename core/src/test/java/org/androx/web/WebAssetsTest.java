// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.web;

import org.androx.testing.Check;

public class WebAssetsTest {
    public void pagesLoadOnlyOurOwnFilesSoTheStrictPolicyAllowsThem() {
        String html = WebAssets.INDEX_HTML;
        Check.isTrue(html.contains("<script src=\"/app.js\"></script>"), "script tag");
        Check.isTrue(html.contains("href=\"/style.css\""), "stylesheet link");
        Check.isTrue(!html.contains("<script>") && !html.contains("<style"), "inline script or style would be blocked");
        Check.isTrue(!html.contains(" onclick=") && !html.contains("style=\""), "inline handlers or styles");
        for (String a : new String[] {WebAssets.INDEX_HTML, WebAssets.APP_JS, WebAssets.STYLE_CSS}) {
            Check.isTrue(!a.contains("http://") && !a.contains("https://") && !a.contains("//cdn"), "external reference");
        }
    }

    public void theScriptNeverBuildsMarkupFromData() {
        String js = WebAssets.APP_JS;
        for (String bad : new String[] {"innerHTML", "outerHTML", "insertAdjacentHTML", "document.write", "eval(", "new Function"}) {
            Check.isTrue(!js.contains(bad), "script uses " + bad);
        }
        Check.isTrue(js.contains("textContent"), "script should set text with textContent");
    }

    public void aSuccessfulStartClearsTheWholeForm() {
        Check.isTrue(WebAssets.APP_JS.contains("el('start-form').reset()"), "the start form keeps old values");
    }

    public void theScriptSendsTheCsrfHeaderAndUsesTheRealEndpoints() {
        String js = WebAssets.APP_JS;
        Check.isTrue(js.contains("X-Androx"), "csrf header");
        for (String e : new String[] {"/api/login", "/api/logout", "/api/cluster", "/api/history", "/api/workloads", "/api/start", "/api/stop"}) {
            Check.isTrue(js.contains(e), "missing endpoint " + e);
        }
    }

    public void thePageHasLoginStartFormAndGraphCanvas() {
        String html = WebAssets.INDEX_HTML;
        for (String id : new String[] {"login", "code", "nodes", "workloads", "graph", "start-form", "logout"}) {
            Check.isTrue(html.contains("id=\"" + id + "\""), "missing #" + id);
        }
    }

    public void assetsHaveNoStrayBackslashesThatJavaWouldReinterpret() {
        Check.isTrue(!WebAssets.APP_JS.contains("\u0007") && !WebAssets.APP_JS.contains("\f"), "control characters in script");
    }
}
