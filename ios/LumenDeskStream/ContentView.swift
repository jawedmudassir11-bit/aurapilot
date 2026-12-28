import SwiftUI

private let ldObsidian = Color(red: 0.071, green: 0.086, blue: 0.125)
private let ldSky = Color(red: 0.537, green: 0.788, blue: 0.973)
private let ldBlue = Color(red: 0.094, green: 0.580, blue: 0.961)
private let ldIndigo = Color(red: 0.220, green: 0.380, blue: 0.910)
private let ldCyan = Color(red: 0.129, green: 0.847, blue: 0.969)

private struct LiquidGlassCard: ViewModifier {
    var radius: CGFloat = 24
    func body(content: Content) -> some View {
        content
            .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: radius, style: .continuous))
            .background(
                RoundedRectangle(cornerRadius: radius, style: .continuous)
                    .fill(LinearGradient(colors: [.white.opacity(0.09), .white.opacity(0.02)], startPoint: .topLeading, endPoint: .bottomTrailing))
            )
            .overlay(
                RoundedRectangle(cornerRadius: radius, style: .continuous)
                    .stroke(LinearGradient(colors: [.white.opacity(0.32), ldSky.opacity(0.22), .white.opacity(0.06)], startPoint: .topLeading, endPoint: .bottomTrailing), lineWidth: 0.9)
            )
    }
}

private extension View {
    func liquidGlass(radius: CGFloat = 24) -> some View { modifier(LiquidGlassCard(radius: radius)) }
}

struct ContentView: View {
    @StateObject private var keyPool = iOSKeyPool()
    @StateObject private var live = iOSGeminiLiveClient()
    @StateObject private var remote = RemoteDesktopClient()
    @StateObject private var updater = iOSUpdater()

    @State private var selectedGenre = "sandbox_survival"
    @State private var liveModel = "models/gemini-live-1"
    @State private var chatText = ""
    @State private var newKey = ""
    @State private var showSettings = false
    @State private var pulse = false

    var body: some View {
        ZStack {
            RadialGradient(colors: [Color(red: 0.11, green: 0.17, blue: 0.29), ldObsidian, .black], center: .topLeading, startRadius: 40, endRadius: 900)
                .ignoresSafeArea()

            VStack(spacing: 12) {
                // Apple Liquid Glass Header Pill
                HStack(spacing: 8) {
                    RoundedRectangle(cornerRadius: 7, style: .continuous)
                        .stroke(LinearGradient(colors: [ldIndigo, ldBlue, ldCyan], startPoint: .bottomLeading, endPoint: .topTrailing), lineWidth: 2.5)
                        .frame(width: 22, height: 22)
                    Text("Lumen").font(.headline.bold()).foregroundStyle(.white)
                    + Text("Desk").font(.headline.bold()).foregroundStyle(ldSky)
                    Text("iOS 4.5").font(.caption2).foregroundStyle(.secondary)
                    Spacer()
                    Button { showSettings = true } label: {
                        Image(systemName: "slider.horizontal.3").foregroundStyle(ldSky)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 10)
                .liquidGlass(radius: 99)

                // Hero Orb + Status
                VStack(spacing: 10) {
                    ZStack {
                        Circle()
                            .fill(LinearGradient(colors: [ldIndigo, ldBlue, ldCyan], startPoint: .topLeading, endPoint: .bottomTrailing))
                            .frame(width: 72, height: 72)
                            .scaleEffect(live.isConnected && pulse ? 1.09 : 1.0)
                            .shadow(color: ldCyan.opacity(live.isConnected ? 0.55 : 0.25), radius: 18)
                        Image(systemName: live.isConnected ? "waveform" : "sparkles")
                            .font(.title2.bold())
                            .foregroundStyle(.white)
                    }
                    .onAppear {
                        withAnimation(.easeInOut(duration: 1.4).repeatForever(autoreverses: true)) { pulse = true }
                        updater.check()
                    }
                    Text(live.status).font(.caption).foregroundStyle(ldSky)
                    HStack(spacing: 10) {
                        Button(live.isConnected ? "Disconnect" : "Start Live Coach") {
                            if live.isConnected {
                                live.disconnect()
                            } else if let k = keyPool.activeKey() {
                                live.connect(apiKey: k, liveModel: liveModel, genreId: selectedGenre)
                            } else {
                                showSettings = true
                            }
                        }
                        .padding(.horizontal, 18).padding(.vertical, 9)
                        .background(LinearGradient(colors: [ldIndigo, ldBlue, ldCyan], startPoint: .leading, endPoint: .trailing), in: Capsule())
                        .foregroundStyle(.white).font(.subheadline.bold())

                        Button("Desktop Link") { remote.ping() }
                            .padding(.horizontal, 14).padding(.vertical, 9)
                            .background(.white.opacity(0.08), in: Capsule())
                            .foregroundStyle(ldSky).font(.subheadline)
                    }
                    Text("iOS Note: Apple blocks third-party touch injection into other apps. iOS runs Live Coaching, Vision OCR, Genre Strategy, and Mac/Windows Remote Control.")
                        .font(.caption2)
                        .foregroundStyle(.white.opacity(0.62))
                        .multilineTextAlignment(.center)
                }
                .padding(14)
                .liquidGlass(radius: 26)

                // Conversation Glass Sheet
                VStack(spacing: 8) {
                    ScrollView {
                        LazyVStack(alignment: .leading, spacing: 8) {
                            ForEach(Array(live.transcript.enumerated()), id: \.offset) { _, line in
                                Text(line)
                                    .font(.caption)
                                    .foregroundStyle(.white.opacity(0.92))
                                    .padding(10)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .background(.white.opacity(0.07), in: RoundedRectangle(cornerRadius: 14))
                            }
                        }
                        .padding(12)
                    }
                    HStack(spacing: 8) {
                        TextField("Ask strategy, OCR, or desktop action…", text: $chatText)
                            .textFieldStyle(.plain)
                            .padding(.horizontal, 14).padding(.vertical, 9)
                            .background(.black.opacity(0.35), in: Capsule())
                        Button {
                            let msg = chatText
                            chatText = ""
                            live.sendText(msg)
                        } label: {
                            Image(systemName: "arrow.up.circle.fill").font(.title2).foregroundStyle(ldCyan)
                        }
                    }
                    .padding(10)
                }
                .liquidGlass(radius: 24)
            }
            .padding(14)
        }
        .sheet(isPresented: $showSettings) {
            NavigationStack {
                Form {
                    Section("Unlimited API Key Pool (\(keyPool.entries.count))") {
                        TextField("Paste 1 or multiple AI Studio keys", text: $newKey)
                        HStack {
                            Button("Add Keys") { keyPool.addBulk(newKey); newKey = "" }
                            Spacer()
                            Button(keyPool.testing ? "Testing…" : "Test All Keys") { keyPool.benchmarkAll() }
                                .disabled(keyPool.testing || keyPool.entries.isEmpty)
                        }
                        ForEach(keyPool.entries) { entry in
                            HStack {
                                Text(entry.masked).font(.caption.monospaced())
                                Spacer()
                                Text(entry.latencyMs > 0 ? "\(entry.health) · \(entry.latencyMs)ms" : entry.health)
                                    .font(.caption2).foregroundStyle(entry.health == "READY" ? ldCyan : .orange)
                            }
                            .swipeActions { Button("Delete", role: .destructive) { keyPool.remove(entry.key) } }
                        }
                    }
                    Section("Live Model & Universal Genre Brain") {
                        TextField("Live Model ID", text: $liveModel)
                        Picker("Genre Brain", selection: $selectedGenre) {
                            ForEach(iOSGenreBrains.all) { g in Text(g.title).tag(g.id) }
                        }
                    }
                    Section("Mac / Windows Remote Control") {
                        TextField("Host URL (e.g. http://100.x.x.x:47921)", text: $remote.host)
                        SecureField("~/.lumendesk/token", text: $remote.token)
                        HStack {
                            Button("Ping Desktop") { remote.ping() }
                            Spacer()
                            Text(remote.status).font(.caption).foregroundStyle(.secondary)
                        }
                    }
                    Section("Updates") {
                        HStack {
                            Text(updater.status)
                            Spacer()
                            Button("Check") { updater.check() }
                        }
                    }
                }
                .navigationTitle("LumenDesk Settings")
                .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { showSettings = false } } }
            }
        }
    }
}
