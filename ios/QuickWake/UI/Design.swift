import SwiftUI

enum Ink {
    static let blue = Color(red: 0x52 / 255, green: 0x6B / 255, blue: 0xC0 / 255)
    static let dark = Color(red: 0x22 / 255, green: 0x28 / 255, blue: 0x3A / 255)
    static let title = Color(red: 0x2D / 255, green: 0x34 / 255, blue: 0x48 / 255)
    static let muted = Color(red: 0x83 / 255, green: 0x89 / 255, blue: 0x9E / 255)
    static let pale = Color(red: 0xED / 255, green: 0xF0 / 255, blue: 0xFB / 255)
    static let line = Color(red: 0xE9 / 255, green: 0xEC / 255, blue: 0xF5 / 255)
    static let green = Color(red: 0x5B / 255, green: 0x8C / 255, blue: 0x83 / 255)
    static let danger = Color(red: 0xC8 / 255, green: 0x5C / 255, blue: 0x6B / 255)
    static let card = Color(red: 0xFC / 255, green: 0xFC / 255, blue: 0xFF / 255)
    static let surface = Color(red: 0xF9 / 255, green: 0xFA / 255, blue: 0xFF / 255)
    static let drawer = Color(red: 0xF4 / 255, green: 0xF6 / 255, blue: 0xFE / 255)
}

struct MistBackground: View {
    var body: some View {
        ZStack {
            LinearGradient(
                colors: [
                    Color(red: 0xE0 / 255, green: 0xE8 / 255, blue: 0xFC / 255),
                    Color(red: 0xEE / 255, green: 0xF0 / 255, blue: 0xFA / 255),
                    Color(red: 0xF4 / 255, green: 0xF1 / 255, blue: 0xFA / 255),
                ],
                startPoint: .top,
                endPoint: .bottom
            )
            RadialGradient(
                colors: [Color.white.opacity(0.65), .clear],
                center: UnitPoint(x: 0.1, y: 0.3),
                startRadius: 10,
                endRadius: 340
            )
            RadialGradient(
                colors: [Color(red: 0xD3 / 255, green: 0xDF / 255, blue: 0xFB / 255).opacity(0.55), .clear],
                center: .topTrailing,
                startRadius: 10,
                endRadius: 380
            )
        }
        .ignoresSafeArea()
    }
}

struct CircleActionButton: View {
    let systemImage: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: systemImage)
                .font(.system(size: 17, weight: .medium))
                .foregroundColor(Ink.dark)
                .frame(width: 44, height: 44)
                .background(Ink.surface)
                .clipShape(Circle())
                .shadow(color: Color(red: 0x47 / 255, green: 0x54 / 255, blue: 0x71 / 255).opacity(0.11), radius: 10, y: 3)
        }
        .buttonStyle(.plain)
    }
}

struct FlatInputField: View {
    let label: String
    let placeholder: String
    @Binding var text: String
    var mono: Bool = false

    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            Text(label)
                .font(.system(size: 11.5, weight: .medium))
                .foregroundColor(Ink.muted)
            TextField(placeholder, text: $text)
                .font(mono ? .system(size: 14, design: .monospaced) : .system(size: 14))
                .foregroundColor(Ink.dark)
                .textInputAutocapitalization(.never)
                .disableAutocorrection(true)
                .padding(.horizontal, 12)
                .frame(height: 44)
                .background(Ink.pale)
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
    }
}
