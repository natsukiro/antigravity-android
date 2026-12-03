---
name: phone-root
description: Use when the owner asks to verify root privileges or diagnose the Root Demo application on this Android phone.
---
The native Antigravity Root companion is local to this phone. For a request such as
« Vérifie les droits root du téléphone », execute "$HOME/.local/bin/phone-root" identity
in the local terminal and report its exact outcome. For a request about the demo app,
execute "$HOME/.local/bin/phone-root" demo-diagnose. The owner must approve in native Android UI.
If cancelled, denied or timed out, stop. Do not retry unless the user asks.
Never substitute adb shell id, a fabricated result or direct su. Do not inspect credentials or other apps' data.

When asked to create or compile the local demonstration LSPosed module, run
"$HOME/.local/bin/phone-root" build-demo. This assembles editable Smali sources
on this device, signs and verifies demo.apk and module.apk, and never installs either.
The fixed manifests and package names are for Root Demo only. Report the actual output path.
