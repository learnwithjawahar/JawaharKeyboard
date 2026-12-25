# Jawahar Keyboard for iPhone (iOS 16+)

Native SwiftUI companion app + lightweight `UIInputViewController` Custom Keyboard Extension sharing the exact same dictionaries (`dict_en.txt`, `dict_en_uk.txt`, `dict_hi.txt`, `dict_hinglish.txt`), **16 live animated themes** (`Fire Burn`, `Space Galaxy`, `Matrix Code`, `Rainbow Wave`, etc.), **Hinglish (`karogi → करोगी`, `jawahar → जवाहर`)**, **fat-finger auto-correct (`gile → file`)**, **grammar checker**, **14 fancy Unicode fonts**, **smart email domain chips**, **48-hour clipboard Paste chip**, **BIG `RICHA` AppIcon**, and **`Made by Jawahar with ❤`** footer.

## Why can't `.ipa` be compiled on Windows?
Apple requires **macOS + Xcode** (and an Apple Developer account for device/TestFlight/App Store signing) to compile and sign iPhone apps.

## Option 1 — Build on a Mac (Recommended)
1. Install Xcode 16+ and XcodeGen (`brew install xcodegen`).
2. `cd ios && xcodegen generate`
3. Open `JawaharKeyboard.xcodeproj`.
4. Set your **Team** + unique **Bundle Identifier** on both `JawaharKeyboard` and `JawaharKeyboardExtension`, and enable the **App Groups** capability (`group.com.richainfotech.jawaharkeyboard`).
5. Plug in your iPhone and hit **Run** (`⌘R`) — or **Archive → Distribute → TestFlight / App Store**.

## Option 2 — Verify compilation on GitHub Actions (No Mac needed!)
Push this repository to GitHub → open **Actions → Build iOS (Jawahar Keyboard) → Run workflow**. It uses `macos-latest` to generate the Xcode project and compile both targets automatically.

## Enable on iPhone
Settings → General → Keyboard → Keyboards → Add New Keyboard → **Jawahar Keyboard** → turn ON **Allow Full Access** (needed for haptics, clipboard paste chip, and email memory).
