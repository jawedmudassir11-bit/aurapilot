import Foundation
import Network
import CoreGraphics
import AppKit

final class HTTPServer {
    static let shared = HTTPServer()

    private var listener: NWListener?
    private let queue = DispatchQueue(label: "com.lumendesk.http", qos: .userInitiated)
    private let workerQueue = DispatchQueue(label: "com.lumendesk.worker", qos: .userInitiated, attributes: .concurrent)

    private init() {}

    func start(port: UInt16) throws {
        let params = NWParameters.tcp
        params.allowLocalEndpointReuse = true
        guard let nwPort = NWEndpoint.Port(rawValue: port) else {
            throw NSError(domain: "LumenDesk", code: 1, userInfo: [NSLocalizedDescriptionKey: "Invalid port"])
        }
        params.requiredLocalEndpoint = NWEndpoint.hostPort(host: .ipv4(.loopback), port: nwPort)

        let listener = try NWListener(using: params)
        listener.newConnectionHandler = { [weak self] conn in self?.handleConnection(conn) }
        listener.stateUpdateHandler = { state in
            if case .failed(let err) = state {
                NSLog("LumenDesk HTTP listener failed: \(err.localizedDescription)")
            }
        }
        self.listener = listener
        listener.start(queue: queue)
    }

    func stop() {
        listener?.cancel()
        listener = nil
    }

    private func handleConnection(_ conn: NWConnection) {
        conn.start(queue: queue)
        readRequest(conn: conn, buffer: Data())
    }

    private func readRequest(conn: NWConnection, buffer: Data) {
        conn.receive(minimumIncompleteLength: 1, maximumLength: 65536) { [weak self] data, _, isComplete, error in
            guard let self = self else { conn.cancel(); return }
            if error != nil { conn.cancel(); return }
            var acc = buffer
            if let data = data { acc.append(data) }

            let sep = Data("\r\n\r\n".utf8)
            if let headerRange = acc.range(of: sep) {
                let headerData = acc.subdata(in: 0..<headerRange.lowerBound)
                guard let headerStr = String(data: headerData, encoding: .utf8),
                      let requestLine = headerStr.components(separatedBy: "\r\n").first else {
                    self.sendResponse(conn: conn, status: "400 Bad Request", contentType: "application/json", body: Data("{\"ok\":false,\"error\":\"Bad headers\"}".utf8))
                    return
                }
                let parts = requestLine.split(separator: " ")
                guard parts.count >= 2 else {
                    self.sendResponse(conn: conn, status: "400 Bad Request", contentType: "application/json", body: Data("{\"ok\":false,\"error\":\"Bad request line\"}".utf8))
                    return
                }
                let method = String(parts[0]).uppercased()
                let rawTarget = String(parts[1])

                var headers: [String: String] = [:]
                for line in headerStr.components(separatedBy: "\r\n").dropFirst() {
                    if let idx = line.firstIndex(of: ":") {
                        let k = line[..<idx].trimmingCharacters(in: .whitespaces).lowercased()
                        let v = line[line.index(after: idx)...].trimmingCharacters(in: .whitespaces)
                        headers[k] = v
                    }
                }

                let contentLength = Int(headers["content-length"] ?? "0") ?? 0
                let bodyStart = headerRange.upperBound
                if acc.count - bodyStart < contentLength && !isComplete {
                    self.readRequest(conn: conn, buffer: acc)
                    return
                }
                let bodyData = contentLength > 0
                    ? acc.subdata(in: bodyStart..<min(acc.count, bodyStart + contentLength))
                    : Data()

                self.dispatch(conn: conn, method: method, rawTarget: rawTarget, headers: headers, body: bodyData)
                return
            }

            if isComplete || acc.count > 2 * 1024 * 1024 { conn.cancel(); return }
            self.readRequest(conn: conn, buffer: acc)
        }
    }

    private func isAuthorized(headers: [String: String], query: [String: String]) -> Bool {
        let expected = AppState.shared.token
        if let auth = headers["authorization"], auth.lowercased().hasPrefix("bearer ") {
            let provided = String(auth.dropFirst(7)).trimmingCharacters(in: .whitespaces)
            if constantTimeEqual(provided, expected) { return true }
        }
        if let qt = query["token"], constantTimeEqual(qt, expected) { return true }
        return false
    }

    private func constantTimeEqual(_ a: String, _ b: String) -> Bool {
        let ab = Array(a.utf8)
        let bb = Array(b.utf8)
        guard ab.count == bb.count else { return false }
        var diff: UInt8 = 0
        for i in 0..<ab.count { diff |= ab[i] ^ bb[i] }
        return diff == 0
    }

    private func dispatch(conn: NWConnection, method: String, rawTarget: String, headers: [String: String], body: Data) {
        let components = URLComponents(string: "http://127.0.0.1" + rawTarget)
        let path = components?.path ?? rawTarget
        var query: [String: String] = [:]
        for item in components?.queryItems ?? [] {
            if let v = item.value { query[item.name] = v }
        }

        if path == "/health" && method == "GET" {
            sendJSON(conn: conn, obj: ["ok": true, "name": "LumenDesk", "version": DesktopUpdater.localVersionName, "platform": "macos", "port": Int(AppState.shared.port), "activeStreams": ScreenCapturer.shared.activeStreamCount()])
            return
        }

        guard isAuthorized(headers: headers, query: query) else {
            sendJSON(conn: conn, status: "401 Unauthorized", obj: [
                "ok": false,
                "error": "Unauthorized. Supply Authorization: Bearer <token> or ?token=<token> from ~/.lumendesk/token."
            ])
            return
        }

        if method == "GET" {
            switch path {
            case "/", "/live":
                let html = DashboardHTML.render(token: AppState.shared.token)
                sendResponse(conn: conn, status: "200 OK", contentType: "text/html; charset=utf-8", body: Data(html.utf8))
                return
            case "/stream.mjpg":
                startMJPEGStream(conn: conn, fps: Double(query["fps"] ?? String(AuraConfig.shared.streamFPS)) ?? 6.0)
                return
            case "/frame.jpg", "/frame.png":
                let fmt = path.hasSuffix(".png") ? "png" : "jpeg"
                let maxW = Int(query["maxWidth"] ?? "1280") ?? 1280
                let q = Double(query["quality"] ?? "0.70") ?? 0.70
                let includeOverlay = (query["includeOverlay"] ?? "false") == "true"
                let drawGrid = (query["grid"] ?? "0") == "1" || (query["grid"] ?? "false") == "true"
                let silent = (query["silent"] ?? "0") == "1"
                let dID = query["displayId"].flatMap { UInt32($0) }
                if !silent { AppState.shared.touchCaptureActivity(label: "Live Viewport Active") }
                ScreenCapturer.shared.captureFrame(format: fmt, maxWidth: maxW, quality: q, includeOverlay: includeOverlay, displayID: dID, drawGrid: drawGrid, isSilentPreview: silent) { [weak self] res in
                    switch res {
                    case .success(let (data, meta)):
                        let extra: [String: String] = [
                            "X-LumenDesk-Display-Id": "\(meta.displayID)",
                            "X-LumenDesk-Bounds": "\(Int(meta.bounds.origin.x)),\(Int(meta.bounds.origin.y)),\(Int(meta.bounds.width)),\(Int(meta.bounds.height))",
                            "X-LumenDesk-Width": "\(meta.imageWidth)",
                            "X-LumenDesk-Height": "\(meta.imageHeight)",
                            "X-LumenDesk-Diff": "\(meta.frameDiffPct)",
                            "X-LumenDesk-Source": meta.source
                        ]
                        self?.sendResponse(conn: conn, status: "200 OK", contentType: fmt == "png" ? "image/png" : "image/jpeg", body: data, extraHeaders: extra)
                    case .failure(let err):
                        self?.sendJSON(conn: conn, status: "500 Internal Server Error", obj: ["ok": false, "error": err.localizedDescription])
                    }
                }
                return
            case "/api/status":
                sendJSON(conn: conn, obj: AppState.shared.statusDictionary())
                return
            case "/api/config":
                sendJSON(conn: conn, obj: ["ok": true, "config": AuraConfig.shared.asDictionary()])
                return
            case "/api/active_app":
                sendJSON(conn: conn, obj: InputController.shared.activeAppInfo())
                return
            case "/api/apps":
                sendJSON(conn: conn, obj: ["ok": true, "apps": AppManager.shared.runningAppsJSON()])
                return
            case "/api/windows":
                sendJSON(conn: conn, obj: ["ok": true, "windows": AppManager.shared.visibleWindowsJSON()])
                return
            case "/api/privacy":
                let st = DesktopPrivacyShield.isFrontmostSensitive()
                sendJSON(conn: conn, obj: ["ok": true, "enabled": DesktopPrivacyShield.enabled, "blockedNow": st.blocked, "app": st.app])
                return
            case "/api/cost":
                sendJSON(conn: conn, obj: DesktopHubState.shared.costJSON())
                return
            case "/api/audit":
                sendJSON(conn: conn, obj: ["ok": true, "entries": DesktopHubState.shared.auditJSON()])
                return
            case "/api/timeline":
                sendJSON(conn: conn, obj: ["ok": true, "steps": DesktopHubState.shared.timelineJSON()])
                return
            case "/api/tasks":
                sendJSON(conn: conn, obj: ["ok": true, "tasks": DesktopHubState.shared.tasksJSON()])
                return
            case "/api/pair_info":
                sendJSON(conn: conn, obj: DesktopHubState.shared.pairInfoJSON())
                return
            case "/api/ollama":
                DesktopHubState.shared.probeOllama { [weak self] info in
                    self?.sendJSON(conn: conn, obj: info)
                }
                return
            case "/api/scopes":
                sendJSON(conn: conn, obj: ["ok": true, "scope": DesktopHubState.shared.permissionScope, "voiceStyle": DesktopHubState.shared.voiceStyle, "safetyGate": DesktopHubState.shared.safetyGateEnabled])
                return
            case "/api/genres":
                sendJSON(conn: conn, obj: ["ok": true, "genres": UniversalDesktopGames.jsonArray()])
                return
            case "/api/som":
                let res = SmartPrecision70.shared.collectAXMarks()
                if res.blocked {
                    sendJSON(conn: conn, status: "403 Forbidden", obj: ["ok": false, "blockedBy": "BANKING_LOCK", "error": "Blocked on sensitive/banking app."])
                    return
                }
                var out: [String: Any] = ["ok": true, "app": res.app, "count": res.marks.count, "marks": res.marks]
                if query["image"] == "1" || query["image"] == "true", let cg = ScreenCapturer.shared.latestRawCGImage(),
                   let jpg = SmartPrecision70.shared.drawMarksOverlay(on: cg, marks: res.marks) {
                    out["imageBase64"] = jpg.base64EncodedString()
                    out["format"] = "jpeg"
                }
                sendJSON(conn: conn, obj: out)
                return
            case "/api/packs":
                runPackBridge(conn: conn, mode: "catalog", payload: nil)
                return
            case "/api/mc/status":
                runMinecraftBridge(conn: conn, mode: "status", payload: nil)
                return
            case "/api/mc/worlds":
                runMinecraftBridge(conn: conn, mode: "worlds", payload: nil)
                return
            case "/api/update_check":
                DesktopUpdater.shared.check(silent: false) { [weak self] avail, errMsg in
                    if let errMsg = errMsg {
                        self?.sendJSON(conn: conn, status: "502 Bad Gateway", obj: [
                            "ok": false,
                            "current": DesktopUpdater.localVersionName,
                            "error": errMsg
                        ])
                    } else {
                        self?.sendJSON(conn: conn, obj: [
                            "ok": true,
                            "current": DesktopUpdater.localVersionName,
                            "updateAvailable": avail != nil,
                            "latest": avail?.effectiveMacVersionName ?? DesktopUpdater.localVersionName,
                            "macDmgUrl": avail?.macDmgUrl ?? "",
                            "notes": avail?.notes ?? ""
                        ])
                    }
                }
                return
            case "/api/motion_strip":
                if let jpg = DesktopMotionBuffer.shared.buildStripJPEG(quality: 0.78) {
                    sendJSON(conn: conn, obj: [
                        "ok": true,
                        "format": "jpeg",
                        "imageBase64": jpg.base64EncodedString(),
                        "note": "2x2 temporal motion strip (t-3, t-2, t-1, NOW)"
                    ])
                } else {
                    sendJSON(conn: conn, status: "404 Not Found", obj: ["ok": false, "error": "Motion buffer warming up — fetch /frame.jpg first."])
                }
                return
            case "/api/ocr":
                if let cg = ScreenCapturer.shared.latestRawCGImage() {
                    let items = DesktopVisionOCR.recognize(image: cg)
                    sendJSON(conn: conn, obj: ["ok": true, "count": items.count, "items": items])
                } else {
                    ScreenCapturer.shared.captureFrame(format: "jpeg", maxWidth: 1920, quality: 0.85, includeOverlay: false, displayID: nil, drawGrid: false) { [weak self] res in
                        switch res {
                        case .success(let (data, _)):
                            if let src = NSImage(data: data)?.cgImage(forProposedRect: nil, context: nil, hints: nil) {
                                let items = DesktopVisionOCR.recognize(image: src)
                                self?.sendJSON(conn: conn, obj: ["ok": true, "count": items.count, "items": items])
                            } else {
                                self?.sendJSON(conn: conn, status: "500 Internal Server Error", obj: ["ok": false, "error": "OCR decode failed"])
                            }
                        case .failure(let err):
                            self?.sendJSON(conn: conn, status: "403 Forbidden", obj: ["ok": false, "error": err.localizedDescription])
                        }
                    }
                }
                return
            case "/api/clipboard":
                sendJSON(conn: conn, obj: ["ok": true, "text": AppManager.shared.readClipboard()])
                return
            case "/api/voice/latest":
                let pop = (query["pop"] ?? "false") == "true"
                var info = AudioAndVoiceEngine.shared.peekLatestVoice()
                if pop {
                    info["pendingCommands"] = AudioAndVoiceEngine.shared.popLatestVoiceQueue()
                }
                sendJSON(conn: conn, obj: info)
                return
            case "/api/screenshot":
                let fmt = query["format"] ?? "jpeg"
                let maxW = Int(query["maxWidth"] ?? "1280") ?? 1280
                let q = Double(query["quality"] ?? "0.70") ?? 0.70
                let includeOverlay = (query["includeOverlay"] ?? "false") == "true"
                let drawGrid = (query["grid"] ?? "0") == "1" || (query["grid"] ?? "false") == "true"
                let dID = query["displayId"].flatMap { UInt32($0) }
                let silent = (query["silent"] ?? "0") == "1"
                if !silent { AppState.shared.touchCaptureActivity(label: "AI Viewing Screen") }
                ScreenCapturer.shared.captureFrame(format: fmt, maxWidth: maxW, quality: q, includeOverlay: includeOverlay, displayID: dID, drawGrid: drawGrid, isSilentPreview: silent) { [weak self] res in
                    switch res {
                    case .success(let (data, meta)):
                        let cursor = InputController.shared.currentCursor()
                        self?.sendJSON(conn: conn, obj: [
                            "ok": true,
                            "format": fmt,
                            "source": meta.source,
                            "imageBase64": data.base64EncodedString(),
                            "imageWidth": meta.imageWidth,
                            "imageHeight": meta.imageHeight,
                            "frameDiffPct": meta.frameDiffPct,
                            "displayID": meta.displayID,
                            "bounds": [
                                "x": meta.bounds.origin.x,
                                "y": meta.bounds.origin.y,
                                "width": meta.bounds.size.width,
                                "height": meta.bounds.size.height
                            ],
                            "scaleX": meta.bounds.size.width / Double(max(1, meta.imageWidth)),
                            "scaleY": meta.bounds.size.height / Double(max(1, meta.imageHeight)),
                            "cursor": ["x": Double(cursor.x), "y": Double(cursor.y)]
                        ])
                    case .failure(let err):
                        self?.sendJSON(conn: conn, status: "403 Forbidden", obj: ["ok": false, "error": err.localizedDescription])
                    }
                }
                return
            default:
                sendJSON(conn: conn, status: "404 Not Found", obj: ["ok": false, "error": "Not found: GET \(path)"])
                return
            }
        }

        guard method == "POST" else {
            sendJSON(conn: conn, status: "404 Not Found", obj: ["ok": false, "error": "Not found: \(method) \(path)"])
            return
        }

        let json: [String: Any]
        if body.isEmpty {
            json = [:]
        } else if let parsed = try? JSONSerialization.jsonObject(with: body) as? [String: Any] {
            json = parsed
        } else {
            sendJSON(conn: conn, status: "400 Bad Request", obj: ["ok": false, "error": "Invalid JSON body"])
            return
        }

        workerQueue.async { [weak self] in
            self?.handlePost(conn: conn, path: path, json: json, query: query)
        }
    }

    private func num(_ v: Any?) -> Double? {
        if let d = v as? Double { return d }
        if let i = v as? Int { return Double(i) }
        if let n = v as? NSNumber { return n.doubleValue }
        return nil
    }

    private func handlePost(conn: NWConnection, path: String, json: [String: Any], query: [String: String] = [:]) {
        do {
            if !DesktopHubState.shared.isAllowed(path: path) {
                DesktopHubState.shared.record(action: path, allowed: false, detail: "Blocked by scope=\(DesktopHubState.shared.permissionScope)")
                sendJSON(conn: conn, status: "403 Forbidden", obj: ["ok": false, "error": "Blocked by permission scope '\(DesktopHubState.shared.permissionScope)'"])
                return
            }
            if let risk = DesktopHubState.shared.checkRisk(action: path, text: "\(json)"), (json["confirmed"] as? Bool) != true {
                DesktopHubState.shared.record(action: path, allowed: false, detail: risk)
                sendJSON(conn: conn, status: "409 Conflict", obj: ["ok": false, "needsConfirmation": true, "warning": risk])
                return
            }
            switch path {
            case "/api/scopes":
                if let sc = json["scope"] as? String { DesktopHubState.shared.permissionScope = sc }
                if let vs = json["voiceStyle"] as? String { DesktopHubState.shared.voiceStyle = vs }
                if let sg = json["safetyGate"] as? Bool { DesktopHubState.shared.safetyGateEnabled = sg }
                if let pe = json["privacyEnabled"] as? Bool { DesktopHubState.shared.privacyEnabled = pe }
                sendJSON(conn: conn, obj: ["ok": true, "scope": DesktopHubState.shared.permissionScope, "voiceStyle": DesktopHubState.shared.voiceStyle, "safetyGate": DesktopHubState.shared.safetyGateEnabled, "privacyEnabled": DesktopHubState.shared.privacyEnabled])
            case "/api/tasks":
                let t = DesktopHubState.shared.addTask(device: (json["device"] as? String) ?? "mac", goal: (json["goal"] as? String) ?? "")
                sendJSON(conn: conn, obj: ["ok": true, "task": t])
            case "/api/demo/start":
                DesktopHubState.shared.startDemo()
                sendJSON(conn: conn, obj: ["ok": true, "recording": true])
            case "/api/demo/stop":
                sendJSON(conn: conn, obj: DesktopHubState.shared.stopDemo(name: (json["name"] as? String) ?? "DemoWorkflow"))
            case "/api/qa_run":
                let expected = (json["expectedTexts"] as? [String]) ?? []
                if let cg = ScreenCapturer.shared.latestRawCGImage() {
                    let ocr = DesktopVisionOCR.recognize(image: cg)
                    let corpus = ocr.compactMap { $0["text"] as? String }.joined(separator: " ").lowercased()
                    let rows = expected.map { lbl -> [String: Any] in
                        let ok = corpus.contains(lbl.lowercased())
                        return ["step": lbl, "passed": ok, "detail": ok ? "Found" : "Missing"]
                    }
                    let passed = rows.filter { ($0["passed"] as? Bool) == true }.count
                    sendJSON(conn: conn, obj: ["ok": true, "passed": passed, "failed": rows.count - passed, "results": rows])
                } else {
                    sendJSON(conn: conn, status: "400 Bad Request", obj: ["ok": false, "error": "Capture a screen frame first."])
                }
            case "/api/relay":
                guard let target = json["targetUrl"] as? String, let url = URL(string: target.trimmingCharacters(in: CharacterSet(charactersIn: "/")) + ((json["path"] as? String) ?? "/api/action")) else {
                    throw InputError.invalidParameter("Provide valid targetUrl.")
                }
                var req = URLRequest(url: url); req.httpMethod = "POST"; req.timeoutInterval = 8
                req.setValue("application/json", forHTTPHeaderField: "Content-Type")
                if let tok = json["token"] as? String, !tok.isEmpty { req.setValue("Bearer \(tok)", forHTTPHeaderField: "Authorization") }
                req.httpBody = try? JSONSerialization.data(withJSONObject: (json["payload"] as? [String: Any]) ?? [:])
                URLSession.shared.dataTask(with: req) { rdata, resp, err in
                    if let err = err { self.sendJSON(conn: conn, status: "502 Bad Gateway", obj: ["ok": false, "error": err.localizedDescription]); return }
                    let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
                    let txt = String(data: rdata ?? Data(), encoding: .utf8) ?? ""
                    self.sendJSON(conn: conn, obj: ["ok": (200...299).contains(code), "statusCode": code, "response": String(txt.prefix(400))])
                }.resume()
            case "/api/move":
                let pt = try InputController.shared.resolvePoint(from: json)
                try InputController.shared.moveMouse(
                    to: pt,
                    duration: num(json["duration"]) ?? 0.35,
                    curve: num(json["curve"]) ?? 0.14,
                    trail: (json["trail"] as? Bool) ?? true,
                    label: json["label"] as? String
                )
                sendJSON(conn: conn, obj: ["ok": true, "x": pt.x, "y": pt.y])

            case "/api/click":
                var pt: CGPoint? = nil
                var clickedDisplayID: CGDirectDisplayID = ScreenCapturer.shared.lastAIMeta()?.displayID ?? CGMainDisplayID()
                if json["x"] != nil || json["nx"] != nil || json["imgX"] != nil || json["gridX"] != nil || json["gridCell"] != nil {
                    let resolved = try InputController.shared.resolvePointWithDisplay(from: json)
                    pt = resolved.point
                    clickedDisplayID = resolved.displayID
                }
                let button = (json["button"] as? String) ?? "left"
                let clicks = (json["clicks"] as? Int) ?? 1
                let precision = (json["precision"] as? Bool) ?? true
                let wantVerify = (json["verify"] as? Bool) == true || (query["verify"] ?? "0") == "1"
                try InputController.shared.click(at: pt, button: button, clicks: clicks, moveDuration: num(json["moveDuration"]) ?? 0.22, precision: precision)
                let finalPt = pt ?? InputController.shared.currentCursor()
                var payload: [String: Any] = ["ok": true, "x": finalPt.x, "y": finalPt.y, "displayID": Int(clickedDisplayID), "button": button, "clicks": clicks, "precision": precision]
                if wantVerify {
                    // Wait briefly for UI hover/click response, then snap verified frame on the EXACT display clicked!
                    usleep(115_000)
                    let dID = clickedDisplayID
                    let b = CGDisplayBounds(dID)
                    let nx = b.width > 0 ? max(0, min(1, (finalPt.x - b.origin.x) / b.width)) : 0.5
                    let ny = b.height > 0 ? max(0, min(1, (finalPt.y - b.origin.y) / b.height)) : 0.5
                    AppState.shared.touchCaptureActivity(label: "Verifying Click")
                    ScreenCapturer.shared.captureFrame(
                        format: "jpeg",
                        maxWidth: 960,
                        quality: 0.68,
                        includeOverlay: false,
                        displayID: dID,
                        drawGrid: true,
                        marker: CGPoint(x: nx, y: ny)
                    ) { [weak self] res in
                        if case .success(let (jpeg, meta)) = res {
                            payload["verifyImageBase64"] = jpeg.base64EncodedString()
                            payload["verifyWidth"] = meta.imageWidth
                            payload["verifyHeight"] = meta.imageHeight
                            payload["verifyDisplayID"] = meta.displayID
                            payload["verifyNx"] = nx
                            payload["verifyNy"] = ny
                        }
                        self?.sendJSON(conn: conn, obj: payload)
                    }
                    return
                }
                sendJSON(conn: conn, obj: payload)

            case "/api/zoom_crop":
                guard let nx = num(json["nx"]), let ny = num(json["ny"]) else {
                    throw InputError.invalidParameter("Provide 'nx' and 'ny' (0..1).")
                }
                let dID = (json["displayId"] as? Int).map { CGDirectDisplayID($0) } ?? (json["displayId"] as? String).flatMap { UInt32($0) }
                let cropFraction = num(json["cropFraction"]) ?? 0.22
                AppState.shared.touchCaptureActivity(label: "Zoom-Verifying Target")
                ScreenCapturer.shared.captureZoomCrop(nx: nx, ny: ny, displayID: dID, cropFraction: cropFraction) { [weak self] res in
                    switch res {
                    case .success(let (jpeg, info)):
                        var out = info
                        out["ok"] = true
                        out["format"] = "jpeg"
                        out["imageBase64"] = jpeg.base64EncodedString()
                        self?.sendJSON(conn: conn, obj: out)
                    case .failure(let err):
                        self?.sendJSON(conn: conn, status: "500 Internal Server Error", obj: ["ok": false, "error": err.localizedDescription])
                    }
                }
                return

            case "/api/click_mark", "/api/smart_click":
                let priv = DesktopPrivacyShield.isFrontmostSensitive()
                if priv.blocked {
                    sendJSON(conn: conn, status: "403 Forbidden", obj: ["ok": false, "blockedBy": "BANKING_LOCK", "error": "Blocked on sensitive/banking app."])
                    return
                }
                var targetPt: CGPoint?
                var chosenMark: SmartPrecision70.Mark?
                var resolvedBy = "coords"
                if let mid = (json["id"] as? Int) ?? (json["markId"] as? Int) {
                    if SmartPrecision70.shared.markByID(mid) == nil { _ = SmartPrecision70.shared.collectAXMarks() }
                    if let m = SmartPrecision70.shared.markByID(mid) {
                        chosenMark = m; targetPt = CGPoint(x: m.rect.midX, y: m.rect.midY); resolvedBy = "som_mark"
                    }
                } else if let q = json["query"] as? String, !q.isEmpty {
                    _ = SmartPrecision70.shared.collectAXMarks()
                    if let m = SmartPrecision70.shared.findMark(query: q) {
                        chosenMark = m; targetPt = CGPoint(x: m.rect.midX, y: m.rect.midY); resolvedBy = "ax_query"
                    }
                }
                if targetPt == nil, path == "/api/smart_click" {
                    targetPt = try InputController.shared.resolvePoint(from: json)
                    resolvedBy = "coords"
                }
                guard let pt = targetPt else {
                    sendJSON(conn: conn, status: "404 Not Found", obj: ["ok": false, "error": "Mark/element not found. Call GET /api/som first."])
                    return
                }
                let beforeCG = ScreenCapturer.shared.latestRawCGImage()
                let btn = (json["button"] as? String) ?? "left"
                let clicks = max(1, min(3, (json["clicks"] as? Int) ?? 1))
                try InputController.shared.click(at: pt, button: btn, clicks: clicks, moveDuration: num(json["moveDuration"]) ?? 0.14)
                let mainB = CGDisplayBounds(CGMainDisplayID())
                let nx = max(0.0, min(1.0, Double(pt.x - mainB.minX) / max(1.0, Double(mainB.width))))
                let ny = max(0.0, min(1.0, Double(pt.y - mainB.minY) / max(1.0, Double(mainB.height))))
                DispatchQueue.global(qos: .userInitiated).asyncAfter(deadline: .now() + 0.16) { [weak self] in
                    ScreenCapturer.shared.captureFrame(format: "jpeg", maxWidth: 1120, quality: 0.72, includeOverlay: false, displayID: nil, drawGrid: true) { vres in
                        var out: [String: Any] = [
                            "ok": true, "resolvedBy": resolvedBy,
                            "x": Int(pt.x), "y": Int(pt.y),
                            "nx": Double(Int(nx * 1000)) / 1000.0,
                            "ny": Double(Int(ny * 1000)) / 1000.0,
                            "button": btn, "clicks": clicks
                        ]
                        if let m = chosenMark { out["id"] = m.id; out["label"] = m.label; out["role"] = m.role }
                        var changedPct = 0.0
                        if case .success(let (vjpg, _)) = vres {
                            out["verifyImageBase64"] = vjpg.base64EncodedString()
                            if let bCG = beforeCG, let aCG = NSImage(data: vjpg)?.cgImage(forProposedRect: nil, context: nil, hints: nil) {
                                changedPct = SmartPrecision70.frameDiffPct(bCG, aCG)
                            }
                        }
                        let uiChanged = changedPct >= 0.8
                        out["changedPct"] = changedPct
                        out["uiChanged"] = uiChanged
                        out["needsRetry"] = !uiChanged
                        if !uiChanged {
                            ScreenCapturer.shared.captureZoomCrop(nx: nx, ny: ny, displayID: nil, cropFraction: 0.20) { zres in
                                if case .success(let (zjpg, _)) = zres {
                                    out["zoomImageBase64"] = zjpg.base64EncodedString()
                                }
                                self?.sendJSON(conn: conn, obj: out)
                            }
                        } else {
                            self?.sendJSON(conn: conn, obj: out)
                        }
                    }
                }
                return

            case "/api/drag":
                guard let fromDict = json["from"] as? [String: Any],
                      let toDict = json["to"] as? [String: Any] else {
                    throw InputError.invalidParameter("Provide 'from' and 'to' coordinate objects.")
                }
                let start = try InputController.shared.resolvePoint(from: fromDict)
                let end = try InputController.shared.resolvePoint(from: toDict)
                try InputController.shared.drag(from: start, to: end, duration: num(json["duration"]) ?? 0.55)
                sendJSON(conn: conn, obj: ["ok": true, "from": ["x": start.x, "y": start.y], "to": ["x": end.x, "y": end.y]])

            case "/api/scroll":
                let dx = Int32(num(json["dx"]) ?? 0)
                let dy = Int32(num(json["dy"]) ?? 0)
                var pt: CGPoint? = nil
                if json["x"] != nil || json["nx"] != nil || json["imgX"] != nil {
                    pt = try InputController.shared.resolvePoint(from: json)
                }
                try InputController.shared.scroll(dx: dx, dy: dy, at: pt, steps: (json["steps"] as? Int) ?? 5)
                sendJSON(conn: conn, obj: ["ok": true, "dx": dx, "dy": dy])

            case "/api/type":
                guard let text = json["text"] as? String else {
                    throw InputError.invalidParameter("Provide 'text' string.")
                }
                try InputController.shared.typeText(text, delayMs: num(json["delayMs"]) ?? 18.0, humanize: (json["humanize"] as? Bool) ?? true)
                sendJSON(conn: conn, obj: ["ok": true, "length": text.count])

            case "/api/key":
                guard let key = json["key"] as? String else {
                    throw InputError.invalidParameter("Provide 'key' string.")
                }
                let mods = (json["modifiers"] as? [String]) ?? []
                try InputController.shared.pressKey(key, modifiers: mods, repeatCount: (json["repeat"] as? Int) ?? 1)
                sendJSON(conn: conn, obj: ["ok": true, "key": key, "modifiers": mods])

            case "/api/open_app":
                guard let name = json["name"] as? String else {
                    throw InputError.invalidParameter("Provide 'name' string.")
                }
                try InputController.shared.openApp(name)
                sendJSON(conn: conn, obj: ["ok": true, "name": name])

            case "/api/app_action":
                guard let action = json["action"] as? String,
                      let target = json["target"] as? String else {
                    throw InputError.invalidParameter("Provide 'action' and 'target'.")
                }
                sendJSON(conn: conn, obj: try AppManager.shared.perform(action: action, target: target))

            case "/api/clipboard":
                guard let text = json["text"] as? String else {
                    throw InputError.invalidParameter("Provide 'text' string.")
                }
                AppManager.shared.writeClipboard(text)
                sendJSON(conn: conn, obj: ["ok": true, "length": text.count])

            case "/api/config":
                AuraConfig.shared.applyUpdates(json)
                sendJSON(conn: conn, obj: ["ok": true, "applied": true])

            case "/api/studio":
                StudioWindowController.shared.show()
                sendJSON(conn: conn, obj: ["ok": true, "studioOpened": true])

            case "/api/session":
                let active = (json["active"] as? Bool) ?? true
                AppState.shared.setSession(active: active, durationSeconds: num(json["durationSeconds"]), label: json["label"] as? String)
                sendJSON(conn: conn, obj: ["ok": true, "sessionActive": active])

            case "/api/glow":
                if let on = json["on"] as? Bool { AppState.shared.setManualGlow(on, label: json["label"] as? String) }
                var cfgUpdates: [String: Any] = [:]
                if let badge = json["badge"] as? Bool { cfgUpdates["showBadge"] = badge }
                if let trail = json["trail"] as? Bool { cfgUpdates["showTrail"] = trail }
                if let ripples = json["ripples"] as? Bool { cfgUpdates["showRipples"] = ripples }
                if let intensity = num(json["intensity"]) { cfgUpdates["glowIntensity"] = intensity }
                if let theme = json["themeID"] as? String { cfgUpdates["themeID"] = theme }
                if !cfgUpdates.isEmpty { AuraConfig.shared.applyUpdates(cfgUpdates) }
                sendJSON(conn: conn, obj: ["ok": true, "glowActive": AppState.shared.isGlowVisible, "manualGlow": AppState.shared.manualGlow])

            case "/api/game/key_down":
                guard let key = json["key"] as? String else { throw InputError.invalidParameter("Provide 'key'.") }
                try GameEngine.shared.keyDown(key, modifiers: (json["modifiers"] as? [String]) ?? [])
                sendJSON(conn: conn, obj: ["ok": true, "heldKeys": GameEngine.shared.heldKeys()])

            case "/api/game/key_up":
                guard let key = json["key"] as? String else { throw InputError.invalidParameter("Provide 'key'.") }
                try GameEngine.shared.keyUp(key, modifiers: (json["modifiers"] as? [String]) ?? [])
                sendJSON(conn: conn, obj: ["ok": true, "heldKeys": GameEngine.shared.heldKeys()])

            case "/api/game/key_hold":
                guard let key = json["key"] as? String else { throw InputError.invalidParameter("Provide 'key'.") }
                try GameEngine.shared.keyHold(key, durationMs: num(json["durationMs"]) ?? 300, modifiers: (json["modifiers"] as? [String]) ?? [])
                sendJSON(conn: conn, obj: ["ok": true, "key": key])

            case "/api/game/combo":
                guard let keys = json["keys"] as? [String] else { throw InputError.invalidParameter("Provide 'keys' array.") }
                try GameEngine.shared.keyCombo(keys, durationMs: num(json["durationMs"]) ?? 280, modifiers: (json["modifiers"] as? [String]) ?? [])
                sendJSON(conn: conn, obj: ["ok": true, "keys": keys])

            case "/api/game/release_all":
                GameEngine.shared.releaseAllKeys()
                sendJSON(conn: conn, obj: ["ok": true, "heldKeys": []])

            case "/api/game/mouse_rel":
                let dx = num(json["dx"]) ?? 0
                let dy = num(json["dy"]) ?? 0
                try GameEngine.shared.moveRelative(dx: dx, dy: dy, steps: (json["steps"] as? Int) ?? 6, durationMs: num(json["durationMs"]) ?? 80)
                sendJSON(conn: conn, obj: ["ok": true, "dx": dx, "dy": dy])

            case "/api/game/rapid_click":
                var pt: CGPoint? = nil
                if json["x"] != nil || json["nx"] != nil || json["imgX"] != nil {
                    pt = try InputController.shared.resolvePoint(from: json)
                }
                try GameEngine.shared.rapidClick(at: pt, button: (json["button"] as? String) ?? "left", count: (json["count"] as? Int) ?? 5, intervalMs: num(json["intervalMs"]) ?? 55)
                sendJSON(conn: conn, obj: ["ok": true])

            case "/api/game/sequence":
                guard let steps = json["steps"] as? [[String: Any]] else { throw InputError.invalidParameter("Provide 'steps' array.") }
                try GameEngine.shared.runSequence(steps)
                sendJSON(conn: conn, obj: ["ok": true, "stepsRun": steps.count])

            case "/api/reflex":
                guard let cmd = json["command"] as? String else { throw InputError.invalidParameter("Provide 'command' string.") }
                let res = ReflexEngine.shared.execute(cmd)
                sendJSON(conn: conn, obj: [
                    "ok": true,
                    "executed": res.executed,
                    "action": res.action,
                    "detail": res.detail,
                    "latencyMs": res.latencyMs
                ])

            case "/api/voice/mode":
                guard let mode = json["mode"] as? String, ["reflex", "dictation", "hybrid"].contains(mode) else {
                    throw InputError.invalidParameter("Mode must be 'reflex', 'dictation', or 'hybrid'.")
                }
                AuraConfig.shared.applyUpdates(["voiceMode": mode])
                sendJSON(conn: conn, obj: ["ok": true, "voiceMode": mode])

            case "/api/voice/listen":
                let on = (json["on"] as? Bool) ?? true
                DispatchQueue.main.async {
                    if on { AudioAndVoiceEngine.shared.startListening() }
                    else { AudioAndVoiceEngine.shared.stopListening() }
                }
                sendJSON(conn: conn, obj: ["ok": true, "listening": on])

            case "/api/voice/speak":
                guard let text = json["text"] as? String else { throw InputError.invalidParameter("Provide 'text'.") }
                let rate = Float(num(json["rate"]) ?? 0.50)
                AudioAndVoiceEngine.shared.speak(text, rate: rate)
                sendJSON(conn: conn, obj: ["ok": true, "spoken": text])

            case "/api/audio/monitor":
                let on = (json["on"] as? Bool) ?? true
                DispatchQueue.main.async {
                    if on { AudioAndVoiceEngine.shared.startSystemAudioMonitor() }
                    else { AudioAndVoiceEngine.shared.stopSystemAudioMonitor() }
                }
                sendJSON(conn: conn, obj: ["ok": true, "monitoring": on])

            case "/api/pause":
                AppState.shared.setPaused(true, reason: json["reason"] as? String)
                sendJSON(conn: conn, obj: ["ok": true, "paused": true])

            case "/api/bank_safe":
                AppState.shared.setPaused(true, reason: "Bank Safe Zero-Trace Shutdown")
                GameEngine.shared.releaseAllKeys()
                GlowOverlayManager.shared.applyState(mode: .paused, text: "Bank Safe", active: false)
                DesktopHubState.shared.clearTimeline()
                sendJSON(conn: conn, obj: ["ok": true, "paused": true, "bankingLock": true, "note": "Control paused, keys released, overlay hidden & timeline cleared."])

            case "/api/packs/run":
                let tName = (json["tool"] as? String) ?? ""
                let tArgs = (json["args"] as? [String: Any]) ?? [:]
                let bankBlocked = DesktopPrivacyShield.isFrontmostSensitive().blocked || AppState.shared.isPaused
                runPackBridge(conn: conn, mode: "run", payload: ["tool": tName, "args": tArgs, "bankBlocked": bankBlocked])

            case "/api/packs/workflow":
                let steps = (json["steps"] as? [[String: Any]]) ?? []
                let dryRun = (json["dryRun"] as? Bool) ?? false
                let bankBlocked = DesktopPrivacyShield.isFrontmostSensitive().blocked || AppState.shared.isPaused
                runPackBridge(conn: conn, mode: "workflow", payload: ["steps": steps, "dryRun": dryRun, "bankBlocked": bankBlocked])

            case "/api/mc/install_datapack":
                let bankBlocked = DesktopPrivacyShield.isFrontmostSensitive().blocked || AppState.shared.isPaused
                let world = (json["world"] as? String) ?? (json["worldName"] as? String) ?? ""
                runMinecraftBridge(conn: conn, mode: "install_datapack", payload: ["world": world, "bankBlocked": bankBlocked])

            case "/api/mc/command":
                let bankBlocked = DesktopPrivacyShield.isFrontmostSensitive().blocked || AppState.shared.isPaused
                var mcPayload: [String: Any] = ["command": (json["command"] as? String) ?? "", "bankBlocked": bankBlocked]
                if let h = json["host"] as? String { mcPayload["host"] = h }
                if let p = json["port"] as? Int { mcPayload["port"] = p }
                runMinecraftBridge(conn: conn, mode: "command", payload: mcPayload)

            case "/api/resume":
                AppState.shared.setPaused(false)
                sendJSON(conn: conn, obj: ["ok": true, "paused": false])

            case "/api/permissions/request":
                let target = (json["target"] as? String) ?? "accessibility"
                DispatchQueue.main.async {
                    if target == "accessibility" {
                        Permissions.requestAccessibilityPrompt()
                        DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { Permissions.openAccessibilitySettings() }
                    } else if target == "screen" {
                        Permissions.requestScreenRecordingPrompt()
                        DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { Permissions.openScreenRecordingSettings() }
                    } else if target == "mic" {
                        AudioAndVoiceEngine.shared.requestVoicePermissions()
                        DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { Permissions.openMicrophoneSettings() }
                    } else if target == "speech" {
                        AudioAndVoiceEngine.shared.requestVoicePermissions()
                        DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { Permissions.openSpeechSettings() }
                    } else if target == "both" {
                        Permissions.requestAccessibilityPrompt()
                        Permissions.requestScreenRecordingPrompt()
                        DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { Permissions.openAccessibilitySettings() }
                    }
                }
                let status = Permissions.status()
                sendJSON(conn: conn, obj: ["ok": true, "accessibility": status.accessibility, "screenRecording": status.screenRecording])

            case "/api/permissions/reveal":
                Permissions.revealAppInFinder()
                sendJSON(conn: conn, obj: ["ok": true])

            case "/api/permissions/reset":
                DispatchQueue.main.async { Permissions.resetStaleTCCAndRelaunch() }
                sendJSON(conn: conn, obj: ["ok": true, "relaunching": true])

            case "/api/relaunch":
                DispatchQueue.main.async { Permissions.relaunchApp() }
                sendJSON(conn: conn, obj: ["ok": true, "relaunching": true])

            default:
                sendJSON(conn: conn, status: "404 Not Found", obj: ["ok": false, "error": "Unknown endpoint: \(path)"])
            }
        } catch {
            sendJSON(conn: conn, status: "400 Bad Request", obj: ["ok": false, "error": error.localizedDescription])
        }
    }

    private func startMJPEGStream(conn: NWConnection, fps: Double) {
        let boundary = "lumendeskframe"
        let header = "HTTP/1.1 200 OK\r\nContent-Type: multipart/x-mixed-replace; boundary=\(boundary)\r\nCache-Control: no-cache, no-store, must-revalidate\r\nPragma: no-cache\r\nConnection: close\r\n\r\n"

        var subID: UUID?
        var closed = false
        let closeLock = NSLock()

        let cleanup: () -> Void = {
            closeLock.lock()
            if closed { closeLock.unlock(); return }
            closed = true
            let id = subID
            subID = nil
            closeLock.unlock()
            if let id = id { ScreenCapturer.shared.unsubscribeStream(id) }
            conn.cancel()
        }

        conn.stateUpdateHandler = { state in
            switch state {
            case .failed, .cancelled: cleanup()
            default: break
            }
        }

        conn.send(content: Data(header.utf8), completion: .contentProcessed { err in
            if err != nil { cleanup(); return }
            let id = ScreenCapturer.shared.subscribeStream(fps: fps) { jpeg in
                AppState.shared.touchCaptureActivity(label: "Live Stream Active")
                closeLock.lock()
                if closed { closeLock.unlock(); return }
                closeLock.unlock()

                var packet = Data("--\(boundary)\r\nContent-Type: image/jpeg\r\nContent-Length: \(jpeg.count)\r\n\r\n".utf8)
                packet.append(jpeg)
                packet.append(Data("\r\n".utf8))
                conn.send(content: packet, completion: .contentProcessed { sendErr in
                    if sendErr != nil { cleanup() }
                })
            }
            closeLock.lock()
            if closed {
                closeLock.unlock()
                ScreenCapturer.shared.unsubscribeStream(id)
            } else {
                subID = id
                closeLock.unlock()
            }
        })
    }

    private func runPackBridge(conn: NWConnection, mode: String, payload: [String: Any]?) {
        runBundledPythonBridge(conn: conn, scriptName: "packs/tool_packs.py", mode: mode, payload: payload)
    }

    private func runMinecraftBridge(conn: NWConnection, mode: String, payload: [String: Any]?) {
        runBundledPythonBridge(conn: conn, scriptName: "packs/mc_rcon.py", mode: mode, payload: payload)
    }

    private func runBundledPythonBridge(conn: NWConnection, scriptName: String, mode: String, payload: [String: Any]?) {
        guard let scriptURL = Bundle.main.resourceURL?.appendingPathComponent(scriptName),
              FileManager.default.fileExists(atPath: scriptURL.path) else {
            sendJSON(conn: conn, status: "500 Internal Server Error", obj: ["ok": false, "error": "Bundled \(scriptName) missing inside app Resources/"])
            return
        }
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            let proc = Process()
            proc.executableURL = URL(fileURLWithPath: "/usr/bin/python3")
            proc.arguments = [scriptURL.path, mode]
            let inPipe = Pipe()
            let outPipe = Pipe()
            let errPipe = Pipe()
            proc.standardInput = inPipe
            proc.standardOutput = outPipe
            proc.standardError = errPipe
            do {
                try proc.run()
                if let p = payload, let data = try? JSONSerialization.data(withJSONObject: p) {
                    inPipe.fileHandleForWriting.write(data)
                }
                inPipe.fileHandleForWriting.closeFile()
                proc.waitUntilExit()
                let outData = outPipe.fileHandleForReading.readDataToEndOfFile()
                if let obj = (try? JSONSerialization.jsonObject(with: outData)) as? [String: Any] {
                    let blocked = (obj["blockedBy"] as? String) == "BANKING_LOCK"
                    let ok = (obj["ok"] as? Bool) ?? false
                    self?.sendJSON(conn: conn, status: blocked ? "403 Forbidden" : (ok ? "200 OK" : "400 Bad Request"), obj: obj)
                } else {
                    let errStr = String(data: errPipe.fileHandleForReading.readDataToEndOfFile(), encoding: .utf8) ?? "Bridge error"
                    self?.sendJSON(conn: conn, status: "500 Internal Server Error", obj: ["ok": false, "error": errStr.trimmingCharacters(in: .whitespacesAndNewlines)])
                }
            } catch {
                self?.sendJSON(conn: conn, status: "500 Internal Server Error", obj: ["ok": false, "error": error.localizedDescription])
            }
        }
    }

    private func sendJSON(conn: NWConnection, status: String = "200 OK", obj: [String: Any]) {
        let data = (try? JSONSerialization.data(withJSONObject: obj, options: [])) ?? Data("{\"ok\":false}".utf8)
        sendResponse(conn: conn, status: status, contentType: "application/json; charset=utf-8", body: data)
    }

    private func sendResponse(conn: NWConnection, status: String, contentType: String, body: Data, extraHeaders: [String: String] = [:]) {
        var headers = "HTTP/1.1 \(status)\r\nContent-Type: \(contentType)\r\nContent-Length: \(body.count)\r\nCache-Control: no-store\r\n"
        for (k, v) in extraHeaders {
            headers += "\(k): \(v)\r\n"
        }
        headers += "Connection: close\r\n\r\n"
        var full = Data(headers.utf8)
        full.append(body)
        conn.send(content: full, completion: .contentProcessed { _ in conn.cancel() })
    }
}
