# Shrink and optimize, but keep every name: error details and stack traces show class
# names, and nothing reached by name (Python, the WebView, saved intents) can go missing.
-dontobfuscate

# Python calls these methods by name (hudlgrab_ytdlp.py). Chaquopy brings the rules for its own classes.
-keep class dev.caleb.hudlgrab.YtDlpBridge$Sink { public *; }

# Pages call this through window.AndroidGrab.
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
