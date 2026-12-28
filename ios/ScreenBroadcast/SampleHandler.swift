import ReplayKit
import CoreImage
import UIKit

/// ReplayKit Broadcast Upload Extension sample handler for live screen-share coaching into the shared App Group container.
class SampleHandler: RPBroadcastSampleHandler {
    private let groupSuite = "group.com.lumendesk.stream"
    private let ciContext = CIContext()
    private var lastWrite: CFTimeInterval = 0

    override func processSampleBuffer(_ sampleBuffer: CMSampleBuffer, with sampleBufferType: RPSampleBufferType) {
        guard sampleBufferType == .video else { return }
        let now = CACurrentMediaTime()
        guard now - lastWrite >= 0.45 else { return }
        lastWrite = now

        guard let pb = CMSampleBufferGetImageBuffer(sampleBuffer) else { return }
        let ci = CIImage(cvPixelBuffer: pb)
        guard let cg = ciContext.createCGImage(ci, from: ci.extent) else { return }
        let ui = UIImage(cgImage: cg)
        guard let jpeg = ui.jpegData(compressionQuality: 0.65),
              let container = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: groupSuite) else { return }
        try? jpeg.write(to: container.appendingPathComponent("latest_frame.jpg"), options: .atomic)
    }
}
