cask "lumendesk" do
  version "5.4.0"
  sha256 "2d94188989981c3ff2fb8a2c731d647f2c3c08af6d368d25e93e9a37be4ef27e"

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
