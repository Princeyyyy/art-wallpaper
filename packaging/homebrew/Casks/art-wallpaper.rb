cask "art-wallpaper" do
  version "5.0.1"
  sha256 "a71790a2df04a110123c4cbc554ee4a8cff6eb2f118f3247b61fdfc8c0b508a3"

  url "https://github.com/Princeyyyy/art-wallpaper/releases/download/v#{version}/ArtWallpaper-#{version}-macOS.dmg",
      verified: "github.com/Princeyyyy/art-wallpaper/"
  name "Art Wallpaper"
  desc "Daily curated open-access museum masterpieces framed on your desktop"
  homepage "https://art-wallpaper.vercel.app/"

  livecheck do
    url :url
    strategy :github_latest
  end

  app "Art Wallpaper.app"

  zap trash: [
    "~/.artwallpaper",
    "~/Library/LaunchAgents/com.prince.artwallpaper.plist",
  ]
end
