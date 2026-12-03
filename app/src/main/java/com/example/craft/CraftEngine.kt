package com.example.craft

import com.example.data.model.DocumentFormat

/**
 * The four Rust/WASM engines (storytold wordcraft, gridcraft, deckcraft, pdfcraft) that open and
 * edit files inside AnyFiles. Each is a prebuilt web bundle under assets/web/<id>/ and speaks the
 * Craft host protocol: `<id>:ready`, `<id>:open`, `<id>:save`, `<id>:dirty`, `<id>:failed`.
 */
enum class CraftEngine(val id: String, val title: String) {
    WORD("wordcraft", "WordCraft"),
    GRID("gridcraft", "GridCraft"),
    DECK("deckcraft", "DeckCraft"),
    PDF("pdfcraft", "PdfCraft");

    companion object {
        fun forFormat(format: DocumentFormat): CraftEngine? = when (format) {
            DocumentFormat.DOCX -> WORD
            DocumentFormat.XLSX -> GRID
            DocumentFormat.PPTX -> DECK
            DocumentFormat.PDF -> PDF
            else -> null
        }
    }
}
