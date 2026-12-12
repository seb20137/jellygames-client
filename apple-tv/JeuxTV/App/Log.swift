import Foundation
import os

/// Journal local lisible : console + fichier (Documents/jeuxtv.log, gardé petit).
enum Log {
    private static let logger = Logger(subsystem: "org.jellygames.tv", category: "app")
    private static let queue = DispatchQueue(label: "org.jellygames.tv.log")
    private static let fileURL: URL = {
        let dir = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
        return dir.appendingPathComponent("jeuxtv.log")
    }()
    private static let fmt: DateFormatter = {
        let f = DateFormatter(); f.dateFormat = "HH:mm:ss.SSS"; return f
    }()

    static func info(_ msg: String) { write("INFO", msg); logger.info("\(msg, privacy: .public)") }
    static func error(_ msg: String) { write("ERR ", msg); logger.error("\(msg, privacy: .public)") }

    private static func write(_ level: String, _ msg: String) {
        let line = "\(fmt.string(from: Date())) \(level) \(msg)\n"
        queue.async {
            if let attrs = try? FileManager.default.attributesOfItem(atPath: fileURL.path),
               let size = attrs[.size] as? Int, size > 512_000 {
                try? FileManager.default.removeItem(at: fileURL)
            }
            if let h = try? FileHandle(forWritingTo: fileURL) {
                h.seekToEndOfFile(); h.write(Data(line.utf8)); try? h.close()
            } else {
                try? Data(line.utf8).write(to: fileURL)
            }
        }
    }

    static func recent(lines: Int = 60) -> String {
        guard let s = try? String(contentsOf: fileURL, encoding: .utf8) else { return "(journal vide)" }
        return s.split(separator: "\n").suffix(lines).joined(separator: "\n")
    }
}
