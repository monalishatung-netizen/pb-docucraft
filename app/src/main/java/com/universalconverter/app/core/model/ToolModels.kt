package com.universalconverter.app.core.model

enum class ToolCategory(val label: String) {
    PDF("PDF & Document Tools"),
    IMAGE("Image & Form Tools"),
    DAILY("Daily Utilities")
}

enum class ToolMode(val label: String) {
    OFFLINE("Offline"),
    ONLINE("Free Online / Open-Source")
}

enum class ToolId {
    MERGE_PDF, SPLIT_PDF, EDIT_PDF, SCAN_TO_PDF, PDF_TO_IMAGE, A4_SHEET, COMPRESS_PDF,
    PDF_WORD, HANDWRITTEN_TO_PDF, INK_WRITE,
    IMAGE_RESIZE, BG_ERASE, SIGNATURE, FORMAT_CONVERT,
    AGE_CALC, ID_PHOTO, MASK_ID, ENHANCE, TABLE_EXCEL, TRANSLATE, QR_CODE, VOICE_TYPE,
    TRANSLATE_PDF, OCR_PDF, PDF_INSIGHT, BLUR_FACE, UPSCALE
}

data class ToolItem(
    val id: ToolId,
    val title: String,
    val description: String,
    val category: ToolCategory,
    val mode: ToolMode,
    val available: Boolean = true
)

object ToolRegistry {
    val all: List<ToolItem> = listOf(
        ToolItem(ToolId.MERGE_PDF, "Merge PDF",
            "Combine many PDFs into one. Pages stay separate, in the order you choose.",
            ToolCategory.PDF, ToolMode.OFFLINE),
        ToolItem(ToolId.SPLIT_PDF, "Split PDF",
            "Extract pages or ranges (e.g. 1-3,5,8-10) into a new PDF.",
            ToolCategory.PDF, ToolMode.OFFLINE),
        ToolItem(ToolId.EDIT_PDF, "Edit PDF Text",
            "Tap a line, retype it, and it is rewritten in place with the same position, size and colour.",
            ToolCategory.PDF, ToolMode.OFFLINE),
        ToolItem(ToolId.TRANSLATE_PDF, "Translate PDF (keeps layout)",
            "Bangla · English · Hindi. Text PDFs are rewritten in place; scanned PDFs are read with OCR and typed over the page.",
            ToolCategory.PDF, ToolMode.ONLINE),
        ToolItem(ToolId.OCR_PDF, "OCR PDF (searchable)",
            "Turns a scanned PDF into one you can search and copy from, looking exactly the same.",
            ToolCategory.PDF, ToolMode.OFFLINE),
        ToolItem(ToolId.PDF_INSIGHT, "PDF Summary & Markdown",
            "Key-sentence summary of a PDF, or convert it to Markdown with headings and lists.",
            ToolCategory.PDF, ToolMode.OFFLINE),
        ToolItem(ToolId.SCAN_TO_PDF, "Auto Edge Scan to PDF",
            "AI scanner (Google, on-device) or camera/gallery with draggable corners, scan filters, PDF output.",
            ToolCategory.PDF, ToolMode.ONLINE),
        ToolItem(ToolId.PDF_TO_IMAGE, "PDF to Image",
            "Convert PDF pages to JPG/PNG and save to Downloads.",
            ToolCategory.PDF, ToolMode.OFFLINE),
        ToolItem(ToolId.A4_SHEET, "A4 ID Card / Dual Page Sheet",
            "Put two ID cards (front/back) or two images/pages on one A4 sheet for printing.",
            ToolCategory.PDF, ToolMode.OFFLINE),
        ToolItem(ToolId.COMPRESS_PDF, "Compress / Resize PDF",
            "Reduce PDF size for upload and sharing, with an optional target size.",
            ToolCategory.PDF, ToolMode.OFFLINE),
        ToolItem(ToolId.PDF_WORD, "PDF ↔ Word (Free Pipeline)",
            "Free pipeline: editable Word that keeps the page design (same look), flowing editable text, or exact-look pages. Word may shift text slightly.",
            ToolCategory.PDF, ToolMode.ONLINE),
        ToolItem(ToolId.HANDWRITTEN_TO_PDF, "Handwritten → Typed PDF",
            "Free OCR (Tesseract / ML Kit), correct the text, then get a typed page in the same layout as your handwriting.",
            ToolCategory.PDF, ToolMode.ONLINE),

        ToolItem(ToolId.INK_WRITE, "Write → Typed Text (Ink)",
            "Write with your finger (Bangla, English, Hindi) and get typed text, then copy it or make a PDF.",
            ToolCategory.PDF, ToolMode.ONLINE),

        ToolItem(ToolId.IMAGE_RESIZE, "Image Resize & Target Size",
            "Set Width × Height (px) and approximate target size (KB/MB). Saves to Downloads.",
            ToolCategory.IMAGE, ToolMode.OFFLINE),
        ToolItem(ToolId.BG_ERASE, "Background Erase & Clean",
            "AI background removal (small model downloads once) or simple mode, plus erase/restore brush. Export PNG or colour.",
            ToolCategory.IMAGE, ToolMode.ONLINE),
        ToolItem(ToolId.SIGNATURE, "Signature Crop & Clean",
            "Crop signature, clean background/contrast, set size for forms.",
            ToolCategory.IMAGE, ToolMode.OFFLINE),
        ToolItem(ToolId.FORMAT_CONVERT, "Image Format Converter",
            "Convert between JPG, PNG and WEBP.",
            ToolCategory.IMAGE, ToolMode.OFFLINE),

        ToolItem(ToolId.ID_PHOTO, "ID / Passport Photo Maker",
            "Finds the face, crops to the exact size, swaps the background, hits a KB target, and makes a printable A4 sheet.",
            ToolCategory.IMAGE, ToolMode.ONLINE),
        ToolItem(ToolId.UPSCALE, "AI Upscale (Real-ESRGAN)",
            "Enlarge 2× or 4× with AI that restores detail and cleans noise. The 5 MB model downloads once.",
            ToolCategory.IMAGE, ToolMode.ONLINE),
        ToolItem(ToolId.BLUR_FACE, "Blur Faces",
            "Finds faces and pixelates, blurs or blacks them out.",
            ToolCategory.IMAGE, ToolMode.OFFLINE),
        ToolItem(ToolId.MASK_ID, "Mask Aadhaar / PAN",
            "Finds ID numbers and blacks them out (Aadhaar: all but the last 4 digits) so you can share safely. Draw extra boxes by hand.",
            ToolCategory.IMAGE, ToolMode.OFFLINE),
        ToolItem(ToolId.ENHANCE, "Photo Enhance & Shadow Cleaner",
            "Removes shadows, evens the paper colour, sharpens, and can enlarge 2×.",
            ToolCategory.IMAGE, ToolMode.OFFLINE),
        ToolItem(ToolId.TABLE_EXCEL, "Table Photo → Excel",
            "Reads a table from a photo and saves it as .xlsx or .csv after you check it.",
            ToolCategory.IMAGE, ToolMode.OFFLINE),

        ToolItem(ToolId.TRANSLATE, "Translate (Bangla · English · Hindi)",
            "Translate typed text, PDF text or text from a photo. Free Google ML Kit models download once.",
            ToolCategory.DAILY, ToolMode.ONLINE),
        ToolItem(ToolId.QR_CODE, "QR & Barcode",
            "Scan with the camera or from a photo, and create QR codes.",
            ToolCategory.DAILY, ToolMode.OFFLINE),
        ToolItem(ToolId.VOICE_TYPE, "Voice Typing",
            "Speak in Bangla, English or Hindi and get editable text, then copy it or save a PDF.",
            ToolCategory.DAILY, ToolMode.ONLINE),
        ToolItem(ToolId.AGE_CALC, "Age & Date Difference",
            "Exact years, months and days between two dates.",
            ToolCategory.DAILY, ToolMode.OFFLINE)
    )
}
