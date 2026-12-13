import Foundation
import Testing
@testable import OpalDeskCore

struct OpalCastWireContractTests {
    @Test func sharedFrameBytesEncodeAndDecodeExactly() throws {
        var root = URL(fileURLWithPath: #filePath)
        for _ in 0..<5 { root.deleteLastPathComponent() }
        let url = root.appendingPathComponent("shared/opalcast/test-vectors/frames.tsv")
        let fixture = try String(contentsOf: url, encoding: .utf8)
        let rows = fixture.split(separator: "\n").filter { !$0.hasPrefix("#") }
        #expect(!rows.isEmpty)
        for row in rows {
            let fields = row.split(separator: "\t").map(String.init)
            try #require(fields.count == 6)
            let code = try #require(UInt8(fields[1]))
            let type = try #require(OpalCastFrameType(rawValue: code))
            let flags = try #require(UInt8(fields[2]))
            let timestamp = try #require(Int64(fields[3]))
            let body = fields[4] == "-" ? "" : fields[4]
            let payload = try #require(Data(base64Encoded: body))
            let golden = try #require(Data(base64Encoded: fields[5]))
            let frame = OpalCastFrame(type: type, flags: flags, timestampUs: timestamp, payload: payload)
            let encoded = try frame.encode()
            #expect(encoded == golden)
            var decoder = OpalCastStreamDecoder()
            decoder.append(golden)
            let decoded = try decoder.decodeAvailableFrames()
            #expect(decoded == [frame])
            #expect(decoder.bufferedByteCount == 0)
        }
    }
}
