package com.cutcraft.export

enum class ExportFormat(
    val extension: String,
    val mimeType: String,
    val requiresPro: Boolean
) {
    PNG_STANDARD(extension = "png", mimeType = "image/png", requiresPro = false),
    PNG_ULTRA_HD(extension = "png", mimeType = "image/png", requiresPro = true),
    WEBP_LOSSLESS(extension = "webp", mimeType = "image/webp", requiresPro = true),
    SVG_EDITABLE_MASK(extension = "svg", mimeType = "image/svg+xml", requiresPro = true),
    SVG_VECTOR_LAYERS(extension = "svg", mimeType = "image/svg+xml", requiresPro = true),
    SVG_SILHOUETTE(extension = "svg", mimeType = "image/svg+xml", requiresPro = true)
}

enum class BackgroundStyle(val requiresPro: Boolean) {
    TRANSPARENT(requiresPro = false),
    SOLID_WHITE(requiresPro = false),
    SOLID_CUSTOM(requiresPro = true),
    GRADIENT_STUDIO(requiresPro = true)
}

data class CutoutStyleOptions(
    val autoTrim: Boolean = true,
    val trimPaddingFraction: Float = 0.04f,
    val backgroundStyle: BackgroundStyle = BackgroundStyle.TRANSPARENT,
    val solidBgColor: Int = 0xFFFFFFFF.toInt(),
    val gradientStartColor: Int = 0xFF0F172A.toInt(),
    val gradientEndColor: Int = 0xFF0D9488.toInt(),
    /** Sticker border thickness as fraction of max dimension (0f = disabled, e.g. 0.018f = crisp sticker outline) */
    val stickerOutlineFraction: Float = 0f,
    val stickerOutlineColor: Int = 0xFFFFFFFF.toInt(),
    val dropShadowEnabled: Boolean = false,
    /** Number of editable vector color layers for SVG_VECTOR_LAYERS */
    val svgColorLayers: Int = 6
) {
    val usesProStyling: Boolean
        get() = backgroundStyle.requiresPro || stickerOutlineFraction > 0f || dropShadowEnabled
}

data class ExportOutcome(
    val displayName: String,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val byteSize: Long,
    val savedLocationHint: String
)
