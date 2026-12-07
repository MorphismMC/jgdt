# JGDT Binding Language (JBL) Syntax Highlighting

TextMate grammar bundle for JGDT Binding Language (`bindings.jgdt`) files.

## IntelliJ IDEA / JetBrains IDEs

1. Open **Settings / Preferences → Editor → TextMate Bundles**.
2. Click **+** and select `editors/jgdt-syntax`.
3. Click **Apply** — all `*.jgdt` files immediately gain syntax highlighting and bracket/comment support.

## VS Code / Antigravity / Cursor

Symlink this directory into your editor's extensions folder and reload the window:

```bash
# VS Code
ln -s "$PWD/editors/jgdt-syntax" ~/.vscode/extensions/jgdt-syntax

# Antigravity
ln -s "$PWD/editors/jgdt-syntax" ~/.antigravity/extensions/jgdt-syntax
```
