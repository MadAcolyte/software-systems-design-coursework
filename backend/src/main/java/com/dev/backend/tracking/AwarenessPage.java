package com.dev.backend.tracking;

/** The page shown after a tracking link is clicked: it reveals that this was an awareness exercise. */
final class AwarenessPage {
    private AwarenessPage() {
    }

    private static final String HTML = """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1">
              <title>Security awareness training</title>
              <style>
                body { font-family: system-ui, Arial, sans-serif; background: #f4f6f8; margin: 0;
                       display: flex; min-height: 100vh; align-items: center; justify-content: center; }
                .card { background: #fff; max-width: 540px; padding: 40px; border-radius: 12px;
                        box-shadow: 0 8px 30px rgba(0,0,0,.08); }
                h1 { color: #c0392b; margin-top: 0; }
                p { color: #333; line-height: 1.6; }
                .tips { background: #fdf3f2; border-left: 4px solid #c0392b; padding: 12px 16px; border-radius: 6px; }
              </style>
            </head>
            <body>
              <div class="card">
                <h1>This was a phishing test</h1>
                <p>The link you just clicked was part of an authorized security-awareness exercise.
                   No harm was done, but a real attacker could have stolen your credentials here.</p>
                <div class="tips">
                  <p><strong>Next time, watch for:</strong></p>
                  <ul>
                    <li>Urgency ("act within 24 hours").</li>
                    <li>A sender address or link that does not match your real systems.</li>
                    <li>Requests to confirm a password or click to "keep access".</li>
                  </ul>
                </div>
                <p>When in doubt, forward the message to your security team instead of clicking.</p>
              </div>
            </body>
            </html>
            """;

    static String html() {
        return HTML;
    }
}
