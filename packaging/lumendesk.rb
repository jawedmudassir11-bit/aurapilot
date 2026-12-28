cask "lumendesk" do
  version "5.0.0"
  sha256 "3c981043854e839f8183b8718334b4b366082cb30803ba7a5b439d715e0ee214"

  url "https://github.com/jawedmudassir11-bit/aurapilot/releases/download/desktop-v#{version}/LumenDesk-macOS-v#{version}-Universal.dmg"
  name "LumenDesk"
  desc "Liquid Glass AI desktop control, 4K60 local preview, OCR, Motion Strip & Universal Genre Brains"
  homepage "https://jawedmudassir11-bit.github.io/aurapilot/"

  depends_on macos: ">= :sonoma"
  app "LumenDesk.app"

  caveats <<~EOS
    LumenDesk.dmg is currently ad-hoc signed. On first launch, right-click LumenDesk.app -> Open.
    Grant Accessibility & Screen Recording in Studio -> Safety & MCP.
    Verify downloads against SHA256SUMS-macos.txt on the GitHub release page.
  EOS
end
