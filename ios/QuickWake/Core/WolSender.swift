import Darwin
import Foundation
import Network

enum MacUtils {
    static func normalize(_ raw: String) -> String? {
        let value = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        let pattern = #"(?i)^(?:[a-f0-9]{12}|[a-f0-9]{2}([:.-])[a-f0-9]{2}(?:\1[a-f0-9]{2}){4}|[a-f0-9]{4}(?:\.[a-f0-9]{4}){2})$"#
        guard value.range(of: pattern, options: .regularExpression) != nil else { return nil }
        return formatInput(value)
    }

    static func formatInput(_ raw: String) -> String {
        var result = ""
        for (index, digit) in raw.filter({ $0.isASCII && $0.isHexDigit }).prefix(12).enumerated() {
            if index > 0 && index.isMultiple(of: 2) { result.append(":") }
            result += digit.uppercased()
        }
        return result
    }

    static func isValid(_ raw: String) -> Bool { normalize(raw) != nil }

    static func isValidIpv4(_ raw: String) -> Bool {
        let parts = raw.trimmingCharacters(in: .whitespacesAndNewlines).split(separator: ".", omittingEmptySubsequences: false)
        return parts.count == 4 && parts.allSatisfy { part in
            guard let value = UInt8(part) else { return false }
            return String(value) == part
        }
    }

    static func buildMagicPacket(_ mac: String) throws -> Data {
        guard let normalized = normalize(mac) else { throw WakeError("请输入有效的 MAC 地址") }
        let bytes = normalized.split(separator: ":").compactMap { UInt8($0, radix: 16) }
        guard bytes.count == 6 else { throw WakeError("MAC 地址格式错误") }
        var packet = Data(repeating: 0xff, count: 6)
        for _ in 0..<16 { packet.append(contentsOf: bytes) }
        return packet
    }
}

struct WolSender {
    func sendDirect(mac: String, targetIp: String, port: Int = 9, repeatCount: Int = 3) async throws -> [String] {
        let sent = try await sendPackets(mac: mac, targetIp: targetIp, port: port, repeatCount: repeatCount)
        var seen = Set<String>()
        return sent.filter { seen.insert($0).inserted }
    }

    func sendPackets(mac: String, targetIp: String, port: Int, repeatCount: Int) async throws -> [String] {
        let packet = try MacUtils.buildMagicPacket(mac)
        let trimmed = targetIp.trimmingCharacters(in: .whitespacesAndNewlines)
        let ip = trimmed.isEmpty ? "255.255.255.255" : trimmed
        guard MacUtils.isValidIpv4(ip), let number = UInt16(exactly: port), number > 0,
              let endpoint = NWEndpoint.Port(rawValue: number), (1...10).contains(repeatCount)
        else { throw WakeError("请检查 IPv4 地址、端口和连发次数") }

        var targets = [ip]
        let subnet = ip.split(separator: ".").prefix(3).joined(separator: ".") + ".255"
        if subnet != ip { targets.append(subnet) }
        if subnet != "255.255.255.255" { targets.append("255.255.255.255") }
        var sent: [String] = []
        var failure: Error?
        for target in targets {
            try Task.checkCancellation()
            do {
                for _ in 0..<repeatCount {
                    try Task.checkCancellation()
                    if target.hasSuffix(".255") {
                        try broadcast(packet, ip: target, port: number)
                    } else {
                        try await send(packet, to: target, port: endpoint)
                    }
                    sent.append("\(target):\(port)")
                }
            } catch {
                try Task.checkCancellation()
                failure = error
            }
        }
        if sent.isEmpty, let failure { throw failure }
        return sent
    }

    private func send(_ packet: Data, to ip: String, port: NWEndpoint.Port) async throws {
        let parameters = NWParameters.udp
        parameters.allowLocalEndpointReuse = true
        let connection = NWConnection(host: NWEndpoint.Host(ip), port: port, using: parameters)
        let queue = DispatchQueue(label: "QuickWake.udp")
        connection.start(queue: queue)
        let timeout = DispatchWorkItem { connection.cancel() }
        queue.asyncAfter(deadline: .now() + 4, execute: timeout)
        defer { timeout.cancel(); connection.cancel() }
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            connection.send(content: packet, completion: .contentProcessed { error in
                if let error { continuation.resume(throwing: error) }
                else { continuation.resume() }
            })
        }
    }

    private func broadcast(_ packet: Data, ip: String, port: UInt16) throws {
        let fd = socket(AF_INET, SOCK_DGRAM, 0)
        guard fd >= 0 else { throw NWError.posix(POSIXErrorCode(rawValue: errno) ?? .EIO) }
        defer { close(fd) }
        var enabled: Int32 = 1
        guard setsockopt(fd, SOL_SOCKET, SO_BROADCAST, &enabled, socklen_t(MemoryLayout<Int32>.size)) == 0
        else { throw NWError.posix(POSIXErrorCode(rawValue: errno) ?? .EIO) }
        var address = sockaddr_in()
        address.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        address.sin_family = sa_family_t(AF_INET)
        address.sin_port = port.bigEndian
        guard inet_pton(AF_INET, ip, &address.sin_addr) == 1 else { throw WakeError("IPv4 地址无效") }
        let written = withUnsafePointer(to: &address) { pointer in
            pointer.withMemoryRebound(to: sockaddr.self, capacity: 1) { destination in
                packet.withUnsafeBytes { bytes in
                    sendto(fd, bytes.baseAddress, bytes.count, 0, destination, socklen_t(MemoryLayout<sockaddr_in>.size))
                }
            }
        }
        guard written == packet.count else { throw NWError.posix(POSIXErrorCode(rawValue: errno) ?? .EIO) }
    }
}
