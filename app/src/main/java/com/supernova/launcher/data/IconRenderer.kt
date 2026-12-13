package com.supernova.launcher.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import java.util.IdentityHashMap
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.core.graphics.drawable.toDrawable
import androidx.core.graphics.scale
import androidx.core.graphics.withClip
import androidx.core.graphics.withTranslation
import kotlin.math.roundToInt


// How raw legacy (non-adaptive, unthemed) icons are made to match the rest
// (reshapeLegacy pref). AUTO rescales their visible content to a uniform
// fraction of the canvas (the old iconNormalize=true behavior); ON also bakes
// a neutral plate behind them so they read like adaptive icons.
enum class ReshapeLegacy {
    OFF,
    AUTO,
    ON;

    companion object {
        // "" derives from the legacy iconNormalize flag.
        fun fromPrefs(prefs: LauncherPrefs): ReshapeLegacy =
            entries.firstOrNull { it.name.equals(prefs.reshapeLegacy, ignoreCase = true) }
                ?: if (prefs.iconNormalize) AUTO else OFF
    }
}

// Flattens any launcher icon (adaptive, legacy, or icon-pack themed) into a
// fixed-size bitmap. Icon-pack back/mask/upon layers are composited here, which
// is also where user-selectable icon shapes plug in.
class IconRenderer(context: Context) {

    private val resources = context.resources
    // How much larger than the base icon the biggest icon on screen is
    // drawn (the icon size settings go to 200%), so a big icon is rendered
    // at its own size rather than a 48dp bitmap stretched soft.
    var resolutionScale: Float = 1f

    // Read each time, from the density now: Display size changes it under a
    // view model that outlives the activity, and the icons stayed at the
    // old resolution.
    val iconSizePx: Int
        get() = (ICON_SIZE_DP * resources.displayMetrics.density * resolutionScale).roundToInt()

    // reshapeLegacy pref: legacy icons get rescaled so their visible content
    // occupies a uniform fraction of the canvas (and, when ON, a plate baked
    // behind them).
    var reshapeLegacy: ReshapeLegacy = ReshapeLegacy.OFF

    // iconNormalization pref (Normalize icon size, #332): with Reshape legacy
    // Off, a legacy icon or a pack's art drawn as it is shrinks to keep
    // within the Material icon guidelines (IconNormalizer); one already
    // inside them keeps its size. Reshape legacy's own resizing replaces it.
    var normalizeSize: Boolean = false

    // The scale a legacy icon or a pack's art drawn as it is gets from
    // Normalize icon size: at most its usual footprint, smaller for one that
    // covers more than the guidelines allow.
    private fun asIsFraction(source: Drawable): Float {
        val usual = 1f - LEGACY_INSET_FRACTION * 2
        if (!normalizeSize || reshapeLegacy != ReshapeLegacy.OFF) return usual
        return minOf(usual, IconNormalizer.scale(source, iconSizePx))
    }

    // iconShadow pref: the flattened icon gets a soft drop shadow baked into
    // the cached bitmap, so binds stay free of per-frame shadow work. The
    // shadow falls outside the icon (ShadowedIconDrawable), which keeps its
    // full size.
    var shadow: Boolean = false

    // iconGlass pref (IconGlass): adaptive icons, and the legacy plate, get a
    // glass pane in place of their background.
    var glass: IconGlass = IconGlass.OFF
    private val glassPainter = GlassPainter()

    fun render(
        source: Drawable,
        decoration: IconPackDecoration? = null,
        shape: IconShape = IconShape.SYSTEM,
        customShape: CustomShapeSpec? = null,
        glass: IconGlass = this.glass,
        fillPackArtworkToShape: Boolean = false,
        preservePackIcon: Boolean = false
    ): Drawable {
        val bitmap = Bitmap.createBitmap(iconSizePx, iconSizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // A user-chosen shape means every icon gets clipped to it, so legacy
        // icons must fill the frame rather than sit inset inside the mask.
        val shapePath = shape.pathFor(iconSizePx.toFloat(), customShape)

        // Only raw legacy icons need it: adaptive icons and pack plates are
        // already uniform, and shaped rendering deliberately overfills.
        val isRawLegacy = shapePath == null &&
            decoration?.backs.isNullOrEmpty() && source !is AdaptiveIconDrawable && !preservePackIcon
        val shouldNormalize = reshapeLegacy != ReshapeLegacy.OFF && isRawLegacy
        // The pane's outline, when there is one: the shadow keeps clear of it.
        val glassMask = drawSource(canvas, source, decoration, shapePath, glass, fillPackArtworkToShape, preservePackIcon)

        // Glass sizes and places a legacy icon itself.
        var flat = if (shouldNormalize && glassMask == null) normalized(bitmap) else bitmap
        // ON: bake a plate behind the (normalized) legacy icon so it reads
        // like an adaptive icon.
        if (reshapeLegacy == ReshapeLegacy.ON && isRawLegacy && glassMask == null) flat = withPlate(flat)
        return if (shadow) withShadow(flat, glassMask) else BitmapDrawable(resources, flat)
    }

    fun renderPackIcon(
        source: Drawable,
        decoration: IconPackDecoration?,
        shape: IconShape,
        customShape: CustomShapeSpec?,
        glass: IconGlass = IconGlass.OFF
    ): Drawable {
        val size = iconSizePx

        // Missing SYSTEM pack entries reuse the existing System variant renderer.
        // Render the app as a standalone circle, then place that finished icon over iconback.
        val systemPackBack = decoration?.backs?.firstOrNull()?.drawable
        if (shape == IconShape.SYSTEM && systemPackBack != null) {
            val output = createBitmap(size, size)
            val canvas = Canvas(output)

            val sourceBitmap = createBitmap(size, size)
            val oldSourceBounds = Rect(source.bounds)
            try {
                source.setBounds(0, 0, size, size)
                drawDrawableWithoutAdaptiveMask(Canvas(sourceBitmap), source)
            } finally {
                source.bounds = oldSourceBounds
            }
            val backBitmap = createBitmap(size, size)
            val oldBackBounds = Rect(systemPackBack.bounds)
            try {
                systemPackBack.setBounds(0, 0, size, size)
                systemPackBack.draw(Canvas(backBitmap))
            } finally {
                systemPackBack.bounds = oldBackBounds
            }
            val tintedBack = tintIconBack(backBitmap, legacyPlateColor(sourceBitmap))
            canvas.drawBitmap(tintedBack, 0f, 0f, null)
            backBitmap.recycle()
            tintedBack.recycle()

            val packScale = decoration.scale.takeIf { it > 0f } ?: 1f
            val systemForegroundPath =
                glassPainter.systemMask(AdaptiveIconDrawable(Color.BLACK.toDrawable(), null), size)
            val shapeCircleFraction = largestInscribedCircleFraction(systemForegroundPath, size)
            val circleFraction = minOf(
                PACK_CIRCLE_CONTENT,
                packScale.coerceIn(0.05f, 1f),
                shapeCircleFraction
            )
            val circleRadius = size * circleFraction / 2f
            val foregroundPath = Path().apply {
                addCircle(size / 2f, size / 2f, circleRadius, Path.Direction.CW)
            }
            val inset = (size - size * circleFraction) / 2f
            canvas.save()
            canvas.clipPath(foregroundPath)
            canvas.drawBitmap(
                sourceBitmap,
                null,
                RectF(inset, inset, size - inset, size - inset),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            )
            canvas.restore()
            sourceBitmap.recycle()

            decoration.upon?.let { upon ->
                val oldUponBounds = Rect(upon.bounds)
                try {
                    upon.setBounds(0, 0, size, size)
                    upon.draw(canvas)
                } finally {
                    upon.bounds = oldUponBounds
                }
            }

            return if (shadow) withShadow(output) else output.toDrawable(resources)
        }

        // Render the app artwork without Android's adaptive mask.
        // The circular crop below is the only mask applied to this artwork.
        val sourceBitmap = createBitmap(size, size)
        val sourceCanvas = Canvas(sourceBitmap)
        val oldSourceBounds = Rect(source.bounds)
        try {
            source.setBounds(0, 0, size, size)
            drawDrawableWithoutAdaptiveMask(sourceCanvas, source)
        } finally {
            source.bounds = oldSourceBounds
        }

        val plateColor = legacyPlateColor(sourceBitmap)
        // SYSTEM follows the active pack's iconmask when one is supplied.
        // Its inverse alpha is applied to the complete generated composition below.
        val packMask = decoration?.mask?.takeIf { shape == IconShape.SYSTEM }
        val usesPackMask = packMask != null
        val systemForegroundPath =
            glassPainter.systemMask(AdaptiveIconDrawable(Color.BLACK.toDrawable(), null), size)
        val platePath = shape.pathFor(size.toFloat(), customShape)
            ?: if (usesPackMask) {
                Path().apply {
                    addRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), Path.Direction.CW)
                }
            } else {
                systemForegroundPath
            }
        val output = createBitmap(size, size)
        val canvas = Canvas(output)
        // Match drawSource(): clip the complete generated composition once.
        // SYSTEM with a pack mask keeps the pack mask as its outer silhouette.
        val shapeSave = canvas.save()
        if (!usesPackMask) canvas.clipPath(platePath)

        // With a pack mask, SYSTEM must use the pack's own background composition.
        // Other shapes keep the generated icon's existing dominant-color plate.
        val hasPackBack = decoration?.backs?.firstOrNull()?.drawable != null
        if (!usesPackMask && !hasPackBack) {
            canvas.drawPath(
                platePath,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = plateColor }
            )
        }

        decoration?.backs?.firstOrNull()?.drawable?.let { back ->
            val backBitmap = createBitmap(size, size)
            val oldBounds = Rect(back.bounds)
            try {
                back.setBounds(0, 0, size, size)
                back.draw(Canvas(backBitmap))
            } finally {
                back.bounds = oldBounds
            }

            val coverScale = if (usesPackMask) 1f else iconBackCoverScale(backBitmap, platePath, size)
            val drawnSize = size * coverScale
            val offset = (size - drawnSize) / 2f
            canvas.save()
            canvas.clipPath(platePath)
            val tintedBack = tintIconBack(backBitmap, plateColor)
            canvas.drawBitmap(
                tintedBack,
                null,
                RectF(offset, offset, offset + drawnSize, offset + drawnSize),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    alpha = 255
                }
            )
            canvas.restore()
            tintedBack.recycle()
            backBitmap.recycle()
        }

        val packScale = decoration?.scale?.takeIf { it > 0f } ?: 1f
        // Keep generated artwork's original circular safe-zone, independently of the pack plate.
        val foregroundBounds = if (usesPackMask) systemForegroundPath else platePath
        val shapeCircleFraction = largestInscribedCircleFraction(foregroundBounds, size)
        val circleFraction = minOf(
            PACK_CIRCLE_CONTENT,
            packScale.coerceIn(0.05f, 1f),
            shapeCircleFraction
        )
        val circleRadius = size * circleFraction / 2f
        val circlePath = Path().apply {
            addCircle(size / 2f, size / 2f, circleRadius, Path.Direction.CW)
        }
        val artworkCanvas = canvas
        val inset = (size - size * circleFraction) / 2f
        artworkCanvas.save()
        artworkCanvas.clipPath(circlePath)
        artworkCanvas.drawBitmap(
            sourceBitmap,
            null,
            RectF(inset, inset, size - inset, size - inset),
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        )
        artworkCanvas.restore()

        if (glass != IconGlass.OFF) {
            artworkCanvas.save()
            artworkCanvas.clipPath(circlePath)
            glassPainter.drawPane(artworkCanvas, glass, plateColor, size, size)
            artworkCanvas.restore()
            glassPainter.drawEdge(artworkCanvas, circlePath, glass, size, size)
        }

        // Match the normal icon-pack renderer: mask the complete composition.
        // The overlay remains above the mask, as it does for mapped pack icons.
        packMask?.let { mask ->
            val maskBitmap = drawableToBitmap(mask)
            val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            }
            artworkCanvas.drawBitmap(maskBitmap, null, Rect(0, 0, size, size), maskPaint)
        }

        decoration?.upon?.let { upon ->
            val oldBounds = Rect(upon.bounds)
            artworkCanvas.save()
            artworkCanvas.clipPath(platePath)
            try {
                upon.setBounds(0, 0, size, size)
                upon.draw(artworkCanvas)
            } finally {
                upon.bounds = oldBounds
                artworkCanvas.restore()
            }
        }

        sourceBitmap.recycle()
        canvas.restoreToCount(shapeSave)
        return if (shadow) withShadow(output, if (usesPackMask) null else platePath) else output.toDrawable(resources)
    }


    // A picture an app made for its shortcut (a contact's photo) that fills
    // its frame: drawn whole across the icon's shape - the chosen one, or
    // the platform's mask with System - enlarged only as far as a round
    // picture needs to cover it. Glass and Reshape legacy's resizing and
    // plate read each photo differently (one filled the icon, the next sat
    // small on a pane, another lost its background to glass), so they leave
    // it alone, as they do a picked picture. With System and Reshape legacy
    // Off it is drawn as it is, like any legacy icon then. Null for one that
    // doesn't fill its frame (a glyph), which is drawn as a legacy icon.
    // With glass, the pane lies over the picture, tinted with its mean colour,
    // so the whole picture still shows through.
    fun renderPicture(
        picture: Bitmap,
        shape: IconShape,
        customShape: CustomShapeSpec?,
        glass: IconGlass = IconGlass.OFF,
        packMask: Drawable? = null
    ): Drawable? {
        val side = picture.width
        // One that isn't square stays clear here, so it is no picture.
        val pixels = IntArray(side * side)
        if (side == picture.height) picture.getPixels(pixels, 0, side, 0, 0, side, side)
        val box = PictureFrame.frame(pixels, side) ?: return null
        val size = iconSizePx
        val shapePath = shape.pathFor(size.toFloat(), customShape)
        val usePackMask = shapePath == null && packMask != null
        val mask = shapePath ?: if (usePackMask) {
            Path().apply {
                addRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), Path.Direction.CW)
            }
        } else {
            glassPainter.systemMask(AdaptiveIconDrawable(Color.BLACK.toDrawable(), null), size)
        }
        val cover = if (PictureFrame.square(pixels, side, box)) {
            1f
        } else {
            PictureFrame.reach(maskPixels(mask, size), size)
        }
        val rendered = filledMask(picture, box, mask, cover, glass)
        if (!usePackMask) return rendered

        val output = createBitmap(size, size)
        val canvas = Canvas(output)
        val oldBounds = Rect(rendered.bounds)
        try {
            rendered.setBounds(0, 0, size, size)
            rendered.draw(canvas)
        } finally {
            rendered.bounds = oldBounds
        }
        val maskBitmap = drawableToBitmap(packMask!!)
        canvas.drawBitmap(
            maskBitmap,
            null,
            Rect(0, 0, size, size),
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            }
        )
        return BitmapDrawable(resources, output)
    }

    // A folder's picked art under the icons' glass: a picture that fills its
    // frame shows through the pane, and one with a clear background sits on it
    // at its own size, never enlarged.
    fun renderFolderArt(source: Drawable, shape: IconShape, customShape: CustomShapeSpec?): Drawable {
        val size = iconSizePx
        val picture = createBitmap(size, size)
        val oldBounds = Rect(source.bounds)
        try {
            source.setBounds(0, 0, size, size)
            drawDrawableWithoutAdaptiveMask(Canvas(picture), source)
        } finally {
            source.bounds = oldBounds
        }
        renderPicture(picture, shape, customShape, glass)?.let { return it }
        val mask = shape.pathFor(size.toFloat(), customShape)
            ?: glassPainter.systemMask(AdaptiveIconDrawable(Color.BLACK.toDrawable(), null), size)
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        canvas.withClip(mask) { glassPainter.drawPane(this, glass, Color.WHITE, size, size) }
        glassPainter.drawEdge(canvas, mask, glass, size, size)
        canvas.drawBitmap(picture, 0f, 0f, null)
        return if (shadow) withShadow(bitmap, mask) else bitmap.toDrawable(resources)
    }

    // A missing icon-pack entry: square artwork is circularly cropped;
    // artwork with transparent corners keeps its original silhouette.




    // An app's own icon, left as it comes. A legacy one that is a tile of its
    // own takes the icon shape at full size, as an adaptive icon does, and a
    // disc of its own is drawn whole at that size (see legacyDisc);
    // rescaling it as a glyph left it smaller than the icons around it, and
    // overfilling a chosen shape cropped its art. A legacy logo is kept
    // whole on a plate of that shape (see legacyLogo). A pack's art, a picked picture
    // and the Original variant don't come here.
    fun renderOwnIcon(source: Drawable, shape: IconShape, customShape: CustomShapeSpec?, glass: IconGlass): Drawable {
        // Some adaptive icons contain only a background. If that background
        // is the complete artwork, treat it like a legacy icon for reshaping.
        val adaptiveBackgroundOnly = source is AdaptiveIconDrawable &&
            source.foreground == null && source.background != null &&
            reshapeLegacy != ReshapeLegacy.OFF && glass == IconGlass.OFF
        val reshapes = (source !is AdaptiveIconDrawable || adaptiveBackgroundOnly) &&
            reshapeLegacy != ReshapeLegacy.OFF && glass == IconGlass.OFF
        val reshaped = if (reshapes) {
            val size = iconSizePx
            val picture = if (adaptiveBackgroundOnly) {
                adaptiveBackgroundBitmap(source as AdaptiveIconDrawable)
            } else {
                createBitmap(size, size).also { bitmap ->
                    val oldBounds = Rect(source.bounds)
                    try {
                        source.setBounds(0, 0, size, size)
                        drawDrawableWithoutAdaptiveMask(Canvas(bitmap), source)
                    } finally {
                        source.bounds = oldBounds
                    }
                }
            }
            if (picture == null) {
                null
            } else {
                val shapePath = shape.pathFor(size.toFloat(), customShape)
                val mask = shapePath ?: glassPainter.systemMask(
                    source as? AdaptiveIconDrawable
                        ?: AdaptiveIconDrawable(Color.BLACK.toDrawable(), null),
                    size
                )
                val plated = shapePath != null || reshapeLegacy == ReshapeLegacy.ON
                val pixels = IntArray(size * size)
                picture.getPixels(pixels, 0, size, 0, 0, size, size)
                val disc = if (adaptiveBackgroundOnly) PictureFrame.disc(pixels, size) else null
                legacyTile(picture, mask)
                    ?: if (disc != null) {
                        adaptiveDiscOnPlate(picture, disc, mask, plated)
                    } else {
                        legacyDisc(picture, mask)
                    }
                    ?: if (plated) legacyLogo(picture, mask) else null
                    // A background-only adaptive drawable is valid artwork even when
                    // it is neither a tile nor a circular disc nor a legacy logo.
                    // Keep its rendered pixels instead of falling back to Android's
                    // adaptive composition path, which can omit this background.
                    ?: if (adaptiveBackgroundOnly) {
                        val output = createBitmap(size, size)
                        val outputCanvas = Canvas(output)
                        outputCanvas.withClip(mask) {
                            if (plated) {
                                drawColor(legacyPlateColor(picture))
                            }
                            drawBitmap(picture, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                        }
                        output.toDrawable(resources)
                    } else null
            }
        } else {
            null
        }
        return reshaped ?: render(source, null, shape, customShape, glass)
    }

    // The System variant keeps adaptive composition intact and normalizes legacy artwork by visible bounds.
    // Its selected shape is applied after legacy sizing, without changing Glass or icon-pack rendering.
    fun renderSystemVariant(source: Drawable, shape: IconShape, customShape: CustomShapeSpec?): Drawable {
        val size = iconSizePx
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        val mask = if (!containsAdaptiveIcon(source) && reshapeLegacy == ReshapeLegacy.OFF) {
            null
        } else {
            shape.pathFor(size.toFloat(), customShape)
        }
        val originalDrawableBounds = IdentityHashMap<Drawable, Rect>()
        captureSystemDrawableBounds(source, originalDrawableBounds)
        try {
            source.setBounds(0, 0, size, size)
            val adaptiveBackgroundOnly = (source as? AdaptiveIconDrawable)?.takeIf {
                it.foreground == null && it.background != null &&
                    reshapeLegacy != ReshapeLegacy.OFF
            }
            when {
                adaptiveBackgroundOnly != null -> {
                    // A background-only adaptive icon has no foreground composition.
                    // Treat its background as Legacy artwork and apply the selected mode.
                    val sourceBitmap = adaptiveBackgroundBitmap(adaptiveBackgroundOnly)
                    if (sourceBitmap != null) {
                        try {
                            drawSystemLegacy(canvas, sourceBitmap, size, mask)
                        } finally {
                            sourceBitmap.recycle()
                        }
                    } else {
                        drawSystemDrawable(canvas, source, size, mask, originalDrawableBounds)
                    }
                }
                containsAdaptiveIcon(source) || reshapeLegacy == ReshapeLegacy.OFF -> {
                    // Ordinary adaptive icons keep their original layer composition.
                    // OFF leaves all Legacy geometry untouched.
                    drawSystemDrawable(canvas, source, size, mask, originalDrawableBounds)
                }
                else -> {
                    // AUTO normalizes as before. ON adds a square plate behind the
                    // same normalized artwork; the selected mask clips both together.
                    val sourceBitmap = createBitmap(size, size)
                    try {
                        drawSystemDrawable(
                            Canvas(sourceBitmap),
                            source,
                            size,
                            null,
                            originalDrawableBounds
                        )
                        drawSystemLegacy(canvas, sourceBitmap, size, mask)
                    } finally {
                        sourceBitmap.recycle()
                    }
                }
            }
        } finally {
            restoreSystemDrawableBounds(source, originalDrawableBounds)
        }
        return if (shadow) withShadow(bitmap, mask) else bitmap.toDrawable(resources)
    }

    // Normalize by complete source geometry, including transparent pixels.
    // Capture bounds before assigning the renderer's output bounds.
    private fun captureSystemDrawableBounds(drawable: Drawable, output: IdentityHashMap<Drawable, Rect>) {
        if (output.containsKey(drawable)) return
        output[drawable] = Rect(drawable.bounds)
        when (drawable) {
            is AdaptiveIconDrawable -> {
                drawable.background?.let { captureSystemDrawableBounds(it, output) }
                drawable.foreground?.let { captureSystemDrawableBounds(it, output) }
            }
            is DrawableWrapper -> drawable.drawable?.let { captureSystemDrawableBounds(it, output) }
            is LayerDrawable -> {
                for (index in 0 until drawable.numberOfLayers) {
                    captureSystemDrawableBounds(drawable.getDrawable(index), output)
                }
            }
        }
    }

    // Restore parents before children because wrappers and adaptive icons update child bounds.
    private fun restoreSystemDrawableBounds(
        drawable: Drawable,
        originalBounds: IdentityHashMap<Drawable, Rect>
    ) {
        originalBounds[drawable]?.let { drawable.bounds = Rect(it) }
        when (drawable) {
            is AdaptiveIconDrawable -> {
                drawable.background?.let { restoreSystemDrawableBounds(it, originalBounds) }
                drawable.foreground?.let { restoreSystemDrawableBounds(it, originalBounds) }
            }
            is DrawableWrapper -> drawable.drawable?.let { restoreSystemDrawableBounds(it, originalBounds) }
            is LayerDrawable -> {
                for (index in 0 until drawable.numberOfLayers) {
                    restoreSystemDrawableBounds(drawable.getDrawable(index), originalBounds)
                }
            }
        }
    }

    private fun drawSystemAdaptive(
        canvas: Canvas,
        icon: AdaptiveIconDrawable,
        size: Int,
        mask: Path?,
        originalBounds: IdentityHashMap<Drawable, Rect>
    ) {
        val frame = Rect(icon.bounds).takeIf { !it.isEmpty } ?: Rect(0, 0, size, size)
        val background = icon.background
        val foreground = icon.foreground
        // Adaptive layers share one composition frame. Android reserves 25% bleed
        // around the parent bounds; retain that geometry for both layers.
        val bleed = (maxOf(frame.width(), frame.height()) *
            AdaptiveIconDrawable.getExtraInsetFraction()).roundToInt()
        val layerBounds = Rect(
            frame.left - bleed,
            frame.top - bleed,
            frame.right + bleed,
            frame.bottom + bleed
        )
        val oldBackgroundBounds = background?.let { Rect(it.bounds) }
        val oldForegroundBounds = foreground?.let { Rect(it.bounds) }
        try {
            background?.let {
                it.bounds = layerBounds
                drawSystemLayers(canvas, it, size, mask, originalBounds)
            }
            foreground?.let {
                it.bounds = layerBounds
                drawSystemLayers(canvas, it, size, mask, originalBounds)
            }
        } finally {
            if (background != null && oldBackgroundBounds != null) background.bounds = oldBackgroundBounds
            if (foreground != null && oldForegroundBounds != null) foreground.bounds = oldForegroundBounds
        }
    }

    // Fit complete Drawable geometry to the full target frame.
    // Intrinsic dimensions take priority; pre-render bounds are the fallback.
    private fun systemContentBounds(drawable: Drawable, frame: Rect, originalBounds: Rect?): Rect {
        val sourceWidth = drawable.intrinsicWidth.takeIf { it > 0 }
            ?: originalBounds?.width()?.takeIf { it > 0 }
            ?: frame.width()
        val sourceHeight = drawable.intrinsicHeight.takeIf { it > 0 }
            ?: originalBounds?.height()?.takeIf { it > 0 }
            ?: frame.height()
        val targetSide = minOf(frame.width(), frame.height()).toFloat()
        val scale = targetSide / maxOf(sourceWidth, sourceHeight).toFloat()
        val width = (sourceWidth * scale).roundToInt().coerceAtLeast(1)
        val height = (sourceHeight * scale).roundToInt().coerceAtLeast(1)
        val centerX = (frame.left + frame.right) / 2
        val centerY = (frame.top + frame.bottom) / 2
        val left = centerX - width / 2
        val top = centerY - height / 2
        return Rect(left, top, left + width, top + height)
    }

    private fun drawSystemDrawable(
        canvas: Canvas,
        drawable: Drawable,
        size: Int,
        mask: Path?,
        originalBounds: IdentityHashMap<Drawable, Rect>
    ) {
        if (drawable is AdaptiveIconDrawable) {
            drawSystemAdaptive(canvas, drawable, size, mask, originalBounds)
            return
        }
        val oldBounds = Rect(drawable.bounds)
        try {
            drawable.bounds = systemContentBounds(drawable, Rect(0, 0, size, size), originalBounds[drawable])
            drawSystemLayers(canvas, drawable, size, mask, originalBounds)
        } finally {
            drawable.bounds = oldBounds
        }
    }

    // Fit the complete legacy bitmap to a common visible-content size.
    // The transform preserves the original image and its transparent margins.
    private fun drawSystemLegacy(canvas: Canvas, source: Bitmap, size: Int, mask: Path?) {
        val pixels = IntArray(size * size)
        source.getPixels(pixels, 0, size, 0, 0, size, size)
        val transform = IconNormalizer.systemLegacyContentTransform(
            pixels,
            size,
            size,
            SYSTEM_LEGACY_CONTENT_FRACTION
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val drawComposition = {
            if (reshapeLegacy == ReshapeLegacy.ON) {
                val plate = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = IconNormalizer.systemLegacyPlateColor(pixels)
                }
                canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), plate)
            }
            canvas.save()
            canvas.translate(
                size / 2f - transform.centerX * transform.scale,
                size / 2f - transform.centerY * transform.scale
            )
            canvas.scale(transform.scale, transform.scale)
            canvas.drawBitmap(source, 0f, 0f, paint)
            canvas.restore()
        }
        if (mask == null) drawComposition() else canvas.withClip(mask) { drawComposition() }
    }

    // Keep wrapper and layer assigned bounds while bypassing Android adaptive masking.
    private fun drawSystemLayers(
        canvas: Canvas,
        drawable: Drawable,
        size: Int,
        mask: Path?,
        originalBounds: IdentityHashMap<Drawable, Rect>
    ) {
        when {
            drawable is AdaptiveIconDrawable ->
                drawSystemAdaptive(canvas, drawable, size, mask, originalBounds)
            drawable is DrawableWrapper && containsAdaptiveIcon(drawable) -> {
                val child = drawable.drawable
                if (child == null) drawSystemLeaf(canvas, drawable, mask)
                else drawSystemLayers(canvas, child, size, mask, originalBounds)
            }
            drawable is LayerDrawable && containsAdaptiveIcon(drawable) -> {
                for (index in 0 until drawable.numberOfLayers) {
                    drawSystemLayers(canvas, drawable.getDrawable(index), size, mask, originalBounds)
                }
            }
            else -> drawSystemLeaf(canvas, drawable, mask)
        }
    }

    private fun drawSystemLeaf(canvas: Canvas, drawable: Drawable, mask: Path?) {
        if (mask == null) drawable.draw(canvas)
        else canvas.withClip(mask) { drawable.draw(this) }
    }

    // Read an adaptive background on its own when it contains a complete circular image.
    private fun adaptiveBackgroundBitmap(source: AdaptiveIconDrawable): Bitmap? {
        val background = source.background ?: return null
        val size = iconSizePx

        // Preserve an InsetDrawable's declared geometry. Unwrapping its child
        // discards the inset and can leave an opaque square covering the Legacy plate.
        if (background is InsetDrawable) {
            val previousBounds = android.graphics.Rect(background.bounds)
            val bitmap = createBitmap(size, size)
            try {
                background.setBounds(0, 0, size, size)
                drawDrawableWithoutAdaptiveMask(Canvas(bitmap), background)
            } finally {
                background.bounds = previousBounds
            }
            return bitmap
        }

        val bleed = (size * AdaptiveIconDrawable.getExtraInsetFraction()).roundToInt()
        val previousBounds = android.graphics.Rect(background.bounds)
        val bitmap = createBitmap(size, size)
        try {
            background.bounds = android.graphics.Rect(-bleed, -bleed, size + bleed, size + bleed)
            drawDrawableWithoutAdaptiveMask(Canvas(bitmap), background)
        } finally {
            background.bounds = previousBounds
        }
        return bitmap
    }

    // Fit a detected circular image inside the selected plate without cropping it.
    private fun adaptiveDiscOnPlate(
        picture: Bitmap,
        disc: IntArray,
        plate: Path,
        plated: Boolean
    ): Drawable {
        if (!plated) return picture.toDrawable(resources)
        val size = iconSizePx
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        canvas.drawPath(
            plate,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = legacyPlateColor(picture) }
        )

        val mask = maskPixels(plate, size)
        val center = (size - 1) / 2f
        var nearestOutside = size / 2f
        for (index in mask.indices) {
            if ((mask[index] ushr 24) >= 128) continue
            val dx = index % size - center
            val dy = index / size - center
            nearestOutside = minOf(nearestOutside, kotlin.math.sqrt(dx * dx + dy * dy))
        }
        val targetRadius = (nearestOutside - 1.5f).coerceAtLeast(1f)
        val left = disc[BakedBacking.LEFT]
        val top = disc[BakedBacking.TOP]
        val right = disc[BakedBacking.RIGHT]
        val bottom = disc[BakedBacking.BOTTOM]
        val sourceDiameter = maxOf(right - left + 1, bottom - top + 1).toFloat()
        val scale = targetRadius * 2f / sourceDiameter
        val sourceCenterX = (left + right + 1) / 2f
        val sourceCenterY = (top + bottom + 1) / 2f

        canvas.save()
        canvas.translate(size / 2f, size / 2f)
        canvas.scale(scale, scale)
        canvas.translate(-sourceCenterX, -sourceCenterY)
        canvas.drawBitmap(
            picture,
            0f,
            0f,
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        )
        canvas.restore()
        return if (shadow) withShadow(bitmap) else bitmap.toDrawable(resources)
    }

    // A pack's own art. It is finished as the pack made it, so Reshape legacy
    // leaves it alone: its resizing shrank it, and its light plate hid white
    // line art. In a chosen shape, art that is one solid body (a tile, a disc,
    // a plate with its logo) takes the shape as before; art drawn on nothing
    // (line art, a glyph) is drawn whole, since the shape's overfill and clip
    // cut its outer lines away.
    fun renderPackArt(source: Drawable, shape: IconShape, customShape: CustomShapeSpec?): Drawable =
        render(
            source,
            decoration = null,
            shape = shape,
            customShape = customShape,
            glass = this.glass,
            fillPackArtworkToShape = true
        )

    // Whether the drawable, drawn at the icon's size, is one solid body.
    private fun solid(source: Drawable): Boolean {
        val size = iconSizePx
        val picture = createBitmap(size, size)
        val oldBounds = Rect(source.bounds)
        try {
            source.setBounds(0, 0, size, size)
            drawDrawableWithoutAdaptiveMask(Canvas(picture), source)
        } finally {
            source.bounds = oldBounds
        }
        val pixels = IntArray(size * size)
        picture.getPixels(pixels, 0, size, 0, 0, size, size)
        picture.recycle()
        return PictureFrame.solid(pixels, size)
    }

    // The tile of a legacy icon cut to the icon's shape; null for one with no
    // tile, which stays a legacy icon.
    private fun legacyTile(picture: Bitmap, mask: Path): Drawable? {
        val size = iconSizePx
        val pixels = IntArray(size * size)
        picture.getPixels(pixels, 0, size, 0, 0, size, size)
        val box = PictureFrame.tile(pixels, size) ?: return null
        // Only as far as its own corners need to reach the mask's, so the art
        // on a rounder tile isn't cropped more than it has to be.
        val cover = PictureFrame.reach(maskPixels(mask, size), size) / PictureFrame.boxReach(pixels, size, box)
        return filledMask(picture, box, mask, cover.coerceAtLeast(1f))
    }

    // A legacy icon that is a disc of its own, drawn whole across the
    // icon's width inside its shape, as big as the icons beside it. As a
    // logo it sat at 72% of them, so at any icon size it looked a size
    // behind (#231). Null for one that isn't a disc.
    private fun legacyDisc(picture: Bitmap, mask: Path): Drawable? {
        val size = iconSizePx
        val pixels = IntArray(size * size)
        picture.getPixels(pixels, 0, size, 0, 0, size, size)
        val box = PictureFrame.disc(pixels, size) ?: return null

        // A circular legacy icon must expand to the selected mask's farthest
        // point. The mask then crops only the excess outside the chosen shape.
        val maskPixels = maskPixels(mask, size)
        val center = size / 2f
        var farthestSquared = 0f
        for (index in maskPixels.indices) {
            if (Color.alpha(maskPixels[index]) <= 8) continue
            val dx = index % size + 0.5f - center
            val dy = index / size + 0.5f - center
            farthestSquared = maxOf(farthestSquared, dx * dx + dy * dy)
        }

        val sourceDiameter = maxOf(
            box[BakedBacking.RIGHT] - box[BakedBacking.LEFT] + 1,
            box[BakedBacking.BOTTOM] - box[BakedBacking.TOP] + 1
        ).toFloat()
        val targetDiameter = kotlin.math.sqrt(farthestSquared) * 2f
        val cover = (targetDiameter / sourceDiameter).coerceAtLeast(1f)
        return filledMask(picture, box, mask, cover)
    }

    // A legacy logo: whole, at the uniform size, on a plate cut to the
    // icon's shape - the chosen one, or the system's, so it matches the
    // icons beside it - (Reshape legacy On) or on nothing (Auto). Drawn
    // across the shape as a tile would be, it lost its edges to the clip.
    private fun legacyLogo(picture: Bitmap, shapePath: Path): Drawable {
        // A logo must reach the same visible bounds as a tile or disc.
        // The selected mask clips excess instead of leaving the logo undersized.
        val logo = normalized(picture, targetFraction = 1f)
        val flat = if (reshapeLegacy == ReshapeLegacy.ON) {
            withPlate(logo, shapePath, SHAPED_PLATE_CONTENT)
        } else {
            logo
        }
        val shaped = createBitmap(iconSizePx, iconSizePx, Bitmap.Config.ARGB_8888)
        Canvas(shaped).withClip(shapePath) {
            drawBitmap(flat, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        }
        return if (shadow) withShadow(shaped) else shaped.toDrawable(resources)
    }

    // The picture's box drawn across the mask, enlarged by cover.
    private fun filledMask(
        picture: Bitmap,
        box: IntArray,
        mask: Path,
        cover: Float,
        glass: IconGlass = IconGlass.OFF
    ): Drawable {
        val size = iconSizePx
        val left = box[BakedBacking.LEFT]
        val top = box[BakedBacking.TOP]
        val right = box[BakedBacking.RIGHT]
        val bottom = box[BakedBacking.BOTTOM]
        val scale = size * cover / maxOf(right - left + 1, bottom - top + 1)
        val offsetX = size / 2f - (left + right + 1) / 2f * scale
        val offsetY = size / 2f - (top + bottom + 1) / 2f * scale
        val bitmap = createBitmap(size, size)
        Canvas(bitmap).withClip(mask) {
            withTranslation(offsetX, offsetY) {
                scale(scale, scale)
                drawBitmap(picture, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            }
            if (glass != IconGlass.OFF) {
                val tint = picture.scale(1, 1)[0, 0]
                glassPainter.drawPane(this, glass, tint or Color.BLACK, size, size)
            }
        }
        if (glass != IconGlass.OFF) glassPainter.drawEdge(Canvas(bitmap), mask, glass, size, size)
        return if (shadow) withShadow(bitmap) else bitmap.toDrawable(resources)
    }

    // The icon onto the canvas: a pack's back, the source - as glass, shaped
    // or plain - then the pack's mask and upon. The glass pane's outline
    // when it drew one.
    private fun drawSource(
        canvas: Canvas,
        source: Drawable,
        decoration: IconPackDecoration?,
        shapePath: Path?,
        glass: IconGlass,
        fillPackArtworkToShape: Boolean,
        preservePackIcon: Boolean
    ): Path? {
        // Apply the selected form to the complete icon-pack composition.
        // Clipping only app artwork leaves a round iconback visible.
        val save = canvas.save()
        try {
            if (shapePath != null) canvas.clipPath(shapePath)

            // Match Supernova's iconback ordering: use the first declared back.
            val back = decoration?.backs?.firstOrNull()?.drawable
            back?.let { iconBack ->
                if (shapePath == null) {
                    val oldBounds = Rect(iconBack.bounds)
                    try {
                        iconBack.setBounds(0, 0, iconSizePx, iconSizePx)
                        iconBack.draw(canvas)
                    } finally {
                        iconBack.bounds = oldBounds
                    }
                } else {
                    val backBitmap = createBitmap(iconSizePx, iconSizePx)
                    val oldBounds = Rect(iconBack.bounds)
                    try {
                        iconBack.setBounds(0, 0, iconSizePx, iconSizePx)
                        iconBack.draw(Canvas(backBitmap))
                    } finally {
                        iconBack.bounds = oldBounds
                    }
                    val coverScale = iconBackCoverScale(backBitmap, shapePath, iconSizePx)
                    val drawnSize = iconSizePx * coverScale
                    val offset = (iconSizePx - drawnSize) / 2f
                    canvas.drawBitmap(
                        backBitmap,
                        null,
                        RectF(offset, offset, offset + drawnSize, offset + drawnSize),
                        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    )
                    backBitmap.recycle()
                }
            }

            val scale = decoration?.scale?.takeIf { it > 0f } ?: 1f
            val glassMask = if (glass != IconGlass.OFF && back == null) {
                val mask = glassShape(source, shapePath)
                // The platform draws its layers at their normal adaptive bleed.
                val bleed = if (source is AdaptiveIconDrawable) {
                    AdaptiveIconDrawable.getExtraInsetFraction()
                } else {
                    0f
                }
                glassPainter.drawIcon(canvas, source, mask, glass, bleed)
                mask
            } else {
                null
            }

            if (glassMask == null && shapePath != null) {
                if (preservePackIcon) {
                    // Finished pack artwork keeps its source scale.
                    // The selected shape clips only the outer silhouette.
                    drawBase(canvas, source, scale, hasBack = back != null, preservePackIcon = true)
                } else {
                    val artworkFillScale = if (fillPackArtworkToShape && back == null) {
                        packArtworkCoverScale(source, shapePath)
                    } else null
                    drawShapedBase(canvas, source, scale, hasBack = back != null, fillScale = artworkFillScale)
                }
            } else if (glassMask == null) {
                drawBase(canvas, source, scale, hasBack = back != null, preservePackIcon = preservePackIcon)
            }

            decoration?.mask?.let { mask ->
                val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                }
                val maskBitmap = drawableToBitmap(mask)
                canvas.drawBitmap(
                    maskBitmap,
                    null,
                    android.graphics.Rect(0, 0, iconSizePx, iconSizePx),
                    maskPaint
                )
            }

            decoration?.upon?.let { upon ->
                upon.setBounds(0, 0, iconSizePx, iconSizePx)
                upon.draw(canvas)
            }
            return glassMask
        } finally {
            canvas.restoreToCount(save)
        }
    }

    // Pick the most common opaque non-white colour for a Legacy plate.
    // Quantized buckets combine nearby shades instead of counting RGB noise.
    private fun legacyPlateColor(bitmap: Bitmap): Int {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        fun dominantColor(includeNearWhite: Boolean): Int? {
            val counts = HashMap<Int, Long>()
            val sums = HashMap<Int, LongArray>()
            for (pixel in pixels) {
                val alpha = Color.alpha(pixel)
                if (alpha < 96) continue
                val red = Color.red(pixel)
                val green = Color.green(pixel)
                val blue = Color.blue(pixel)
                val nearWhite = red >= 224 && green >= 224 && blue >= 224 &&
                    maxOf(red, green, blue) - minOf(red, green, blue) <= 24
                if (!includeNearWhite && nearWhite) continue

                val key = ((red shr 4) shl 8) or ((green shr 4) shl 4) or (blue shr 4)
                counts[key] = (counts[key] ?: 0L) + alpha.toLong()
                val sum = sums.getOrPut(key) { LongArray(4) }
                sum[0] += red.toLong() * alpha
                sum[1] += green.toLong() * alpha
                sum[2] += blue.toLong() * alpha
                sum[3] += alpha.toLong()
            }
            val key = counts.maxByOrNull { it.value }?.key ?: return null
            val sum = sums.getValue(key)
            val weight = sum[3].coerceAtLeast(1)
            val red = (sum[0].toFloat() / weight).roundToInt().coerceIn(0, 255)
            val green = (sum[1].toFloat() / weight).roundToInt().coerceIn(0, 255)
            val blue = (sum[2].toFloat() / weight).roundToInt().coerceIn(0, 255)
            return if (red == 0 && green == 0 && blue == 0) {
                val lighten = 0.22f
                Color.rgb(
                    (255f * lighten).roundToInt(),
                    (255f * lighten).roundToInt(),
                    (255f * lighten).roundToInt()
                )
            } else {
                val darken = 0.78f
                Color.rgb(
                    (red * darken).roundToInt().coerceIn(0, 255),
                    (green * darken).roundToInt().coerceIn(0, 255),
                    (blue * darken).roundToInt().coerceIn(0, 255)
                )
            }
        }

        // Prefer a chromatic dominant colour, but retain white/grey artwork as a valid source.
        return dominantColor(includeNearWhite = false)
            ?: dominantColor(includeNearWhite = true)
            ?: PLATE_COLOR
    }

    // Recolour a pack background through its grayscale luminance.
    // Alpha, texture, gradients and other background effects remain intact.
    private fun tintIconBack(bitmap: Bitmap, tintColor: Int): Bitmap {
        val red = Color.red(tintColor) / 255f
        val green = Color.green(tintColor) / 255f
        val blue = Color.blue(tintColor) / 255f
        val matrix = android.graphics.ColorMatrix(
            floatArrayOf(
                red * 0.213f, red * 0.715f, red * 0.072f, 0f, 0f,
                green * 0.213f, green * 0.715f, green * 0.072f, 0f, 0f,
                blue * 0.213f, blue * 0.715f, blue * 0.072f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        val output = createBitmap(bitmap.width, bitmap.height)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = android.graphics.ColorMatrixColorFilter(matrix)
        }
        Canvas(output).drawBitmap(bitmap, 0f, 0f, paint)
        return output
    }

    private fun largestInscribedCircleFraction(shape: Path, size: Int): Float {
        val maskBitmap = createBitmap(size, size)
        Canvas(maskBitmap).drawPath(
            shape,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        )
        val maskPixels = IntArray(size * size)
        maskBitmap.getPixels(maskPixels, 0, size, 0, 0, size, size)

        val center = size / 2f
        var low = 0f
        var high = size / 2f
        repeat(14) {
            val radius = (low + high) / 2f
            val radiusSquared = radius * radius
            var fits = true
            loop@ for (y in 0 until size) {
                val dy = y + 0.5f - center
                for (x in 0 until size) {
                    val dx = x + 0.5f - center
                    if (dx * dx + dy * dy <= radiusSquared &&
                        Color.alpha(maskPixels[y * size + x]) < 250
                    ) {
                        fits = false
                        break@loop
                    }
                }
            }
            if (fits) low = radius else high = radius
        }
        maskBitmap.recycle()
        return (low * 2f / size).coerceIn(0.05f, 1f)
    }

    private fun packArtworkCoverScale(source: Drawable, shape: Path): Float {
        val size = iconSizePx
        val adaptiveBackground = (source as? AdaptiveIconDrawable)?.background
        if (source is AdaptiveIconDrawable && adaptiveBackground == null) return 1f
        val sourceBitmap = createBitmap(size, size)
        val oldBounds = Rect(source.bounds)
        val artwork = adaptiveBackground ?: source
        val oldArtworkBounds = Rect(artwork.bounds)
        try {
            source.setBounds(0, 0, size, size)
            artwork.setBounds(0, 0, size, size)
            if (adaptiveBackground != null) {
                drawDrawableWithoutAdaptiveMask(Canvas(sourceBitmap), artwork)
            } else {
                drawDrawableWithoutAdaptiveMask(Canvas(sourceBitmap), source)
            }
        } finally {
            source.bounds = oldBounds
            artwork.bounds = oldArtworkBounds
        }

        val pixels = IntArray(size * size)
        sourceBitmap.getPixels(pixels, 0, size, 0, 0, size, size)
        val outside = BooleanArray(size * size)
        val queue = IntArray(size * size)
        var head = 0
        var tail = 0
        fun add(index: Int) {
            if (!outside[index] && Color.alpha(pixels[index]) <= 8) {
                outside[index] = true
                queue[tail++] = index
            }
        }
        for (x in 0 until size) {
            add(x)
            add((size - 1) * size + x)
        }
        for (y in 0 until size) {
            add(y * size)
            add(y * size + size - 1)
        }
        while (head < tail) {
            val index = queue[head++]
            val x = index % size
            val y = index / size
            if (x > 0) add(index - 1)
            if (x + 1 < size) add(index + 1)
            if (y > 0) add(index - size)
            if (y + 1 < size) add(index + size)
        }
        sourceBitmap.recycle()
        if (tail == 0) return 1f

        val shapeBitmap = createBitmap(size, size)
        Canvas(shapeBitmap).drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        val shapePixels = IntArray(size * size)
        shapeBitmap.getPixels(shapePixels, 0, size, 0, 0, size, size)
        shapeBitmap.recycle()

        fun covers(scale: Float): Boolean {
            val center = size / 2f
            for (y in 0 until size) {
                for (x in 0 until size) {
                    if (Color.alpha(shapePixels[y * size + x]) <= 8) continue
                    val sx = ((x + 0.5f - center) / scale + center).toInt()
                    val sy = ((y + 0.5f - center) / scale + center).toInt()
                    if (sx !in 0 until size || sy !in 0 until size || outside[sy * size + sx]) return false
                }
            }
            return true
        }

        if (covers(1f)) return 1f
        var low = 1f
        var high = 3f
        if (!covers(high)) return high
        repeat(16) {
            val middle = (low + high) / 2f
            if (covers(middle)) high = middle else low = middle
        }
        return high
    }

    private fun iconBackCoverScale(back: Bitmap, shape: Path, size: Int): Float {
        val shapeBitmap = createBitmap(size, size)
        Canvas(shapeBitmap).drawPath(
            shape,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        )
        val testBitmap = createBitmap(size, size)
        val testCanvas = Canvas(testBitmap)
        val shapePixels = IntArray(size * size)
        val backPixels = IntArray(size * size)
        shapeBitmap.getPixels(shapePixels, 0, size, 0, 0, size, size)
        var scale = 1f
        while (scale <= 3f) {
            testBitmap.eraseColor(Color.TRANSPARENT)
            val drawnSize = size * scale
            val offset = (size - drawnSize) / 2f
            testCanvas.drawBitmap(
                back,
                null,
                RectF(offset, offset, offset + drawnSize, offset + drawnSize),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            )
            testBitmap.getPixels(backPixels, 0, size, 0, 0, size, size)
            var covered = true
            for (index in shapePixels.indices) {
                if (Color.alpha(shapePixels[index]) > 8 && Color.alpha(backPixels[index]) < 8) {
                    covered = false
                    break
                }
            }
            if (covered) {
                shapeBitmap.recycle()
                testBitmap.recycle()
                return scale
            }
            scale += 0.05f
        }
        shapeBitmap.recycle()
        testBitmap.recycle()
        return 3f
    }

    // A neutral plate - rounded, or cut to a chosen shape - with the icon
    // content inset onto it, matching the footprint adaptive icons render at.
    private fun withPlate(bitmap: Bitmap, shapePath: Path? = null, content: Float = PLATE_CONTENT): Bitmap {
        val output = Bitmap.createBitmap(iconSizePx, iconSizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val platePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = legacyPlateColor(bitmap) }
        canvas.drawPath(shapePath ?: platePath(iconSizePx, PLATE_RADIUS_FRACTION), platePaint)
        val inset = (iconSizePx * (1f - content) / 2f)
        canvas.drawBitmap(
            bitmap, null,
            RectF(inset, inset, iconSizePx - inset, iconSizePx - inset),
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        )
        return output
    }

    // The glass icon's outline: the chosen shape; with System, the
    // platform's mask, or for a legacy icon the rounded plate Reshape legacy
    // icons would give it.
    private fun glassShape(source: Drawable, shapePath: Path?): Path =
        shapePath ?: (source as? AdaptiveIconDrawable)?.let { glassPainter.systemMask(it, iconSizePx) }
            ?: platePath(iconSizePx, PLATE_RADIUS_FRACTION)

    // Stamps a blurred alpha silhouette under the icon: ~30% black, 2dp blur,
    // nudged 1dp down. Runs once per render, inside the cache, not per bind.
    // The shadow gets a margin of its own around the full-size icon, and the
    // drawable draws that margin past its bounds. It used to be carved out of
    // the icon, as Launcher3's icons give up a margin inside their box, which
    // drew every icon 6dp under the size it was set to.
    // A glass icon's shadow is cast by its outline, not its pixels - a pane
    // is mostly see-through - and only what falls outside the pane is kept,
    // since a shadow seen through glass just muddies it.
    private fun withShadow(bitmap: Bitmap, glassMask: Path? = null): Drawable {
        val size = iconSizePx
        val density = resources.displayMetrics.density * resolutionScale
        val margin = ((SHADOW_BLUR_DP + SHADOW_OFFSET_Y_DP) * density).roundToInt()
        val blurPaint = Paint().apply {
            maskFilter = android.graphics.BlurMaskFilter(
                SHADOW_BLUR_DP * density, android.graphics.BlurMaskFilter.Blur.NORMAL
            )
        }
        val offsets = IntArray(2)
        val solid = glassMask?.let { mask ->
            createBitmap(size, size).also {
                Canvas(it).drawPath(mask, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK })
            }
        }
        val silhouette = (solid ?: bitmap).extractAlpha(blurPaint, offsets)
        solid?.recycle()
        val output = Bitmap.createBitmap(size + 2 * margin, size + 2 * margin, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SHADOW_COLOR }
        canvas.drawBitmap(
            silhouette,
            (margin + offsets[0]).toFloat(),
            margin + offsets[1] + SHADOW_OFFSET_Y_DP * density,
            shadowPaint
        )
        silhouette.recycle()
        if (glassMask != null) {
            val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
            canvas.withTranslation(margin.toFloat(), margin.toFloat()) { drawPath(glassMask, clear) }
        }
        canvas.drawBitmap(bitmap, margin.toFloat(), margin.toFloat(), null)
        return ShadowedIconDrawable(output, margin)
    }

    // Finds the opaque bounding box and rescales it to the requested canvas fraction.
    private fun normalized(bitmap: Bitmap, targetFraction: Float = NORMALIZED_CONTENT): Bitmap {
        val pixels = IntArray(iconSizePx * iconSizePx)
        bitmap.getPixels(pixels, 0, iconSizePx, 0, 0, iconSizePx, iconSizePx)
        var minX = iconSizePx
        var minY = iconSizePx
        var maxX = -1
        var maxY = -1
        var y = 0
        while (y < iconSizePx) {
            var x = 0
            val rowBase = y * iconSizePx
            while (x < iconSizePx) {
                if ((pixels[rowBase + x] ushr 24) > ALPHA_THRESHOLD) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
                x += 2
            }
            y += 2
        }
        if (maxX < 0) return bitmap

        val contentSize = maxOf(maxX - minX + 1, maxY - minY + 1).toFloat()
        val scale = (iconSizePx * targetFraction.coerceIn(0.01f, 1f)) / contentSize
        if (scale in 0.95f..1.05f) return bitmap

        val output = Bitmap.createBitmap(iconSizePx, iconSizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val contentCx = (minX + maxX + 1) / 2f
        val contentCy = (minY + maxY + 1) / 2f
        canvas.translate(iconSizePx / 2f - contentCx * scale, iconSizePx / 2f - contentCy * scale)
        canvas.scale(scale, scale)
        canvas.drawBitmap(bitmap, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        return output
    }

    private fun drawBase(
        canvas: Canvas,
        source: Drawable,
        packScale: Float,
        hasBack: Boolean,
        preservePackIcon: Boolean = false
    ) {
        // A finished icon from a pack keeps its full source frame.
        // Other icons retain IconViewer sizing and Normalize icon size.
        val fraction = when {
            preservePackIcon -> 1f
            hasBack -> packScale.coerceIn(0.3f, 1f)
            containsAdaptiveIcon(source) -> 1f
            else -> asIsFraction(source)
        }
        val drawnSize = (iconSizePx * fraction).roundToInt()
        val offset = (iconSizePx - drawnSize) / 2
        source.setBounds(offset, offset, offset + drawnSize, offset + drawnSize)
        drawDrawableWithoutAdaptiveMask(canvas, source)
    }

    private fun drawShapedBase(canvas: Canvas, source: Drawable, packScale: Float, hasBack: Boolean, fillScale: Float? = null) {
        if (containsAdaptiveIcon(source)) {
            val backgroundScale = fillScale
                ?: if (hasBack) packScale.coerceIn(0.3f, 1f) else LEGACY_SHAPE_FILL
            val oldBounds = Rect(source.bounds)
            try {
                source.setBounds(0, 0, iconSizePx, iconSizePx)
                drawDrawableWithoutAdaptiveMask(
                    canvas,
                    source,
                    backgroundScale = backgroundScale
                )
            } finally {
                source.bounds = oldBounds
            }
            return
        }
        if (hasBack) {
            drawBase(canvas, source, packScale, hasBack = true)
            return
        }
        val drawnSize = (iconSizePx * (fillScale ?: LEGACY_SHAPE_FILL)).roundToInt()
        val offset = (iconSizePx - drawnSize) / 2
        val oldBounds = Rect(source.bounds)
        try {
            source.setBounds(offset, offset, offset + drawnSize, offset + drawnSize)
            source.draw(canvas)
        } finally {
            source.bounds = oldBounds
        }
    }

    // The pack ships one mask used by every icon; rasterize it once instead
    // of on each render.
    private var maskMemo: Pair<Drawable, Bitmap>? = null

    private fun drawableToBitmap(drawable: Drawable): Bitmap {
        (drawable as? BitmapDrawable)?.bitmap?.let { return it }
        maskMemo?.let { (memoDrawable, memoBitmap) ->
            if (memoDrawable === drawable) return memoBitmap
        }
        val bitmap = Bitmap.createBitmap(iconSizePx, iconSizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, iconSizePx, iconSizePx)
        drawable.draw(canvas)
        maskMemo = drawable to bitmap
        return bitmap
    }

    private fun drawAdaptiveLayers(
        canvas: Canvas,
        source: AdaptiveIconDrawable,
        bounds: Rect,
        applyAdaptiveBleed: Boolean,
        backgroundScale: Float = 1f
    ) {
        // Adaptive bleed exists to let Android's mask crop the artwork.
        // The System variant owns its shape, so it must draw the original layer bounds.
        val layerBounds = if (applyAdaptiveBleed) {
            val bleed = (maxOf(bounds.width(), bounds.height()) *
                AdaptiveIconDrawable.getExtraInsetFraction()).roundToInt()
            Rect(
                bounds.left - bleed,
                bounds.top - bleed,
                bounds.right + bleed,
                bounds.bottom + bleed
            )
        } else {
            Rect(bounds)
        }
        val background = source.background
        val foreground = source.foreground
        val backgroundBounds = if (backgroundScale > 1f) {
            val centerX = layerBounds.exactCenterX()
            val centerY = layerBounds.exactCenterY()
            val halfWidth = layerBounds.width() * backgroundScale / 2f
            val halfHeight = layerBounds.height() * backgroundScale / 2f
            Rect(
                (centerX - halfWidth).roundToInt(),
                (centerY - halfHeight).roundToInt(),
                (centerX + halfWidth).roundToInt(),
                (centerY + halfHeight).roundToInt()
            )
        } else {
            layerBounds
        }
        val previousBackgroundBounds = background?.let { Rect(it.bounds) }
        val previousForegroundBounds = foreground?.let { Rect(it.bounds) }
        try {
            background?.let {
                it.bounds = backgroundBounds
                drawDrawableWithoutAdaptiveMask(canvas, it, applyAdaptiveBleed)
            }
            foreground?.let {
                it.bounds = layerBounds
                drawDrawableWithoutAdaptiveMask(canvas, it, applyAdaptiveBleed)
            }
        } finally {
            if (background != null && previousBackgroundBounds != null) background.bounds = previousBackgroundBounds
            if (foreground != null && previousForegroundBounds != null) foreground.bounds = previousForegroundBounds
        }
    }

    private fun drawDrawableWithoutAdaptiveMask(
        canvas: Canvas,
        drawable: Drawable,
        applyAdaptiveBleed: Boolean = true,
        backgroundScale: Float = 1f
    ) {
        if (!containsAdaptiveIcon(drawable)) {
            drawable.draw(canvas)
            return
        }
        when (drawable) {
            is AdaptiveIconDrawable ->
                drawAdaptiveLayers(
                    canvas,
                    drawable,
                    Rect(drawable.bounds),
                    applyAdaptiveBleed,
                    backgroundScale
                )
            is DrawableWrapper -> drawable.drawable?.let {
                // Wrapper bounds already include its insets and gravity.
                drawDrawableWithoutAdaptiveMask(canvas, it, applyAdaptiveBleed, backgroundScale)
            } ?: drawable.draw(canvas)
            is LayerDrawable -> {
                // LayerDrawable has already assigned each child its layer bounds.
                for (index in 0 until drawable.numberOfLayers) {
                    drawDrawableWithoutAdaptiveMask(
                        canvas,
                        drawable.getDrawable(index),
                        applyAdaptiveBleed,
                        backgroundScale
                    )
                }
            }
            else -> drawable.draw(canvas)
        }
    }

    private fun containsAdaptiveIcon(drawable: Drawable): Boolean =
        when (drawable) {
            is AdaptiveIconDrawable -> true
            is DrawableWrapper -> drawable.drawable?.let(::containsAdaptiveIcon) == true
            is LayerDrawable -> (0 until drawable.numberOfLayers).any {
                containsAdaptiveIcon(drawable.getDrawable(it))
            }
            else -> false
        }

    companion object {
        // The pixels behind a rendered icon, for code that reads them (cache
        // accounting, the dominant color); null for anything else.
        fun bitmapOf(icon: Drawable): Bitmap? =
            (icon as? BitmapDrawable)?.bitmap ?: (icon as? ShadowedIconDrawable)?.bitmap

        internal fun generatedPackForegroundFraction(packScale: Float): Float =
            minOf(PACK_CIRCLE_CONTENT, packScale.coerceIn(0.05f, 1f))

        private const val LEGACY_FILE_CROP_PX = 2
        private const val PACK_CIRCLE_CONTENT = 0.72f
        private const val ICON_SIZE_DP = 48f
        private const val LEGACY_INSET_FRACTION = 0.04f
        private const val LEGACY_SHAPE_FILL = 1.18f
        private const val ADAPTIVE_BLEED = 0.12f
        // AdaptiveIconDrawable's own: its layers reach a quarter past the icon.
        private const val PLATFORM_BLEED = 0.25f
        private const val SYSTEM_LEGACY_CONTENT_FRACTION = 1f
        private const val NORMALIZED_CONTENT = 0.72f
        private const val ALPHA_THRESHOLD = 40
        // White like the platform's default adaptive plate; content sits at
        // roughly the adaptive foreground safe-zone fraction.
        private const val PLATE_COLOR = 0xFFF3F3F3.toInt()
        private const val PLATE_RADIUS_FRACTION = 0.25f
        private const val PLATE_CONTENT = 0.66f
        // On a plate cut to the icon's shape the logo is the whole icon, not a
        // glyph in a safe zone: about 68% of the shape with the uniform size,
        // which a square logo's corners still clear in a circle.
        private const val SHAPED_PLATE_CONTENT = 0.94f
        private const val SHADOW_BLUR_DP = 2f
        private const val SHADOW_OFFSET_Y_DP = 1f
        private const val SHADOW_COLOR = 0x4D000000
    }
}

// A mask drawn solid at the icon size, read back.
private fun maskPixels(mask: Path, size: Int): IntArray {
    val bitmap = createBitmap(size, size)
    Canvas(bitmap).drawPath(mask, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK })
    val pixels = IntArray(size * size)
    bitmap.getPixels(pixels, 0, size, 0, 0, size, size)
    bitmap.recycle()
    return pixels
}

// The rounded plate Reshape legacy icons sit on, as an outline.
private fun platePath(size: Int, radiusFraction: Float): Path {
    val radius = size * radiusFraction
    return Path().apply {
        addRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), radius, radius, Path.Direction.CW)
    }
}
