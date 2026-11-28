# Free Package Manager Distribution (Winget & Homebrew Cask)

All manifests in this directory are generated with verified SHA-256 checksums for **v5.0.1** and require **$0** to publish.

## 1. Windows Winget (`microsoft/winget-pkgs`)
Submit the three YAML files in `packaging/winget/` via a free pull request to [microsoft/winget-pkgs](https://github.com/microsoft/winget-pkgs) under:
```
manifests/p/Prince/ArtWallpaper/5.0.1/
```
Or run Microsoft's free `wingetcreate` tool:
```powershell
winget install Microsoft.WingetCreate
wingetcreate submit packaging/winget/
```
Once merged, Windows users install in one command:
```powershell
winget install Prince.ArtWallpaper
```

## 2. macOS Homebrew Cask (Free Personal Tap)
1. Create a public GitHub repo named `homebrew-tap` under `Princeyyyy`.
2. Copy `packaging/homebrew/Casks/art-wallpaper.rb` into `Casks/art-wallpaper.rb` in that repo.
3. macOS users can then install and upgrade immediately in one command:
```bash
brew install --cask princeyyyy/tap/art-wallpaper
```
