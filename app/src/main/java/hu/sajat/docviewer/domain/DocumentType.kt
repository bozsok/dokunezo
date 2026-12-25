package hu.sajat.docviewer.domain

/**
 * Az alkalmazás által támogatott dokumentumtípusok.
 */
enum class DocumentType(val extension: String) {
    DOC("doc"),
    DOCX("docx"),
    XLS("xls"),
    XLSX("xlsx"),
    PPT("ppt"),
    PPTX("pptx"),
    PDF("pdf"),
    UNKNOWN("");

    val isPdf: Boolean
        get() = this == PDF

    val isOffice: Boolean
        get() = this == DOC || this == DOCX || this == XLS || this == XLSX || this == PPT || this == PPTX
}
