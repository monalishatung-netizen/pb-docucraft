# PB Docucraft

100% free Android toolkit (Kotlin + Jetpack Compose + Material 3). No paid APIs, no cloud.

## Tools
| Tool | Mode |
|---|---|
| Edit PDF Text (tap a line, retype in place; Latin + Bangla/Hindi, optional flatten) | Offline |
| Merge PDF (vector, keeps text) | Offline |
| Split PDF (vector, keeps text) | Offline |
| Auto Edge Scan to PDF (Google AI scanner, or camera/gallery with draggable corners, 4 filters) | Offline |
| PDF to Image (JPG/PNG, 72/150/300 dpi) | Offline |
| A4 ID Card / Dual Page Sheet | Offline |
| Compress / Resize PDF (optional target size, A4 resize) | Offline |
| PDF <-> Word (Editable same-look / Editable flowing / Exact look) | Free Online / Open-Source |
| Handwritten -> Typed PDF (Tesseract or ML Kit; same-layout typed page or plain text PDF; correction step) | Free Online / Open-Source |
| Write -> Typed Text (finger writing, Bangla/English/Hindi, ML Kit Digital Ink) | Free Online / Open-Source (model downloads once) |
| Image Resize + Target Size, Format Converter (JPG/PNG/WEBP) | Offline |
| Background Erase & Clean (AI U2-Net or simple auto + brush, PNG/colour) | Offline (AI model downloads once) |
| Signature Crop & Clean | Offline |
| ID / Passport Photo Maker (face detect + AI background, exact size, KB target, A4 sheet) | Free Online / Open-Source (AI model downloads once) |
| Mask Aadhaar / PAN (auto + hand-drawn black boxes) | Offline |
| Photo Enhance & Shadow Cleaner | Offline |
| Table Photo -> Excel (.xlsx/.csv) | Offline |
| Translate Bangla/English/Hindi (ML Kit) | Free Online / Open-Source (language models download once) |
| QR & Barcode (scan + create) | Offline |
| Voice Typing (phone speech service) | Free Online / Open-Source |
| OCR engines everywhere: ML Kit, Tesseract (tessdata_best), PaddleOCR (ONNX) | see each tool |
| Translate PDF (keeps layout; text PDFs in place, scanned PDFs via OCR) | Free Online / Open-Source |
| OCR PDF (invisible text layer, searchable) | Offline |
| PDF Summary (key sentences) & PDF -> Markdown | Offline |
| AI Upscale 2x/4x (Real-ESRGAN-General-x4v3, ONNX) | Free Online / Open-Source (5 MB model downloads once) |
| Blur Faces | Offline |
| Age & Date Difference | Offline |

"Free Online / Open-Source" tools use open-source engines; the OCR tool downloads free language
packs once (needs INTERNET), everything else never touches the network.

## Build
- GitHub: push the repo; the workflow `.github/workflows/android-build.yml` builds a debug APK
  and uploads it as an artifact (no Gradle wrapper needed).
- Local: open in Android Studio (JDK 17), or run `gradle assembleDebug`.
- Output files are saved to `Downloads/UniversalConverter` (min SDK 29, no storage permission).

## Embedding in another app
Copy the `com.universalconverter.app` package (+ `res/xml/converter_file_paths.xml`, the `<provider>`
and INTERNET permission from the manifest, and the dependencies from `app/build.gradle.kts`), then:

    ConverterHubScreen(onExit = { /* leave the tool */ })

It uses the host's MaterialTheme and needs no NavHost. Or turn `app` into an Android library module.
