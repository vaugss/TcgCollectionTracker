# Branding

- `logo.jpg`: the app logo (1024×1024). The launcher icon and the system splash icon are made from it.
- `make_icons.ps1`: regenerates those images (Windows PowerShell, uses System.Drawing):

      .\branding\make_icons.ps1 -Logo (Resolve-Path branding\logo.jpg).Path -Res (Resolve-Path app\src\main\res).Path

  It writes `mipmap-*/ic_launcher_foreground.png`, `mipmap-*/ic_launcher_monochrome.png` and
  `drawable-*/splash_icon.png`. Only the xxhdpi and xxxhdpi splash icons are kept in the app
  (Android scales them down); delete the others after running it.
