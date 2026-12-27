package com.example.media

import android.graphics.Bitmap
import com.example.model.ManualAdjustments
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 100% on-device, non-destructive manual photo & Remini-style portrait beauty engine.
 *
 * Strictly preserves facial geometry, identity, eyes, nose, lips, jawline, beard, hair,
 * clothes, and background — zero warping, zero AI regeneration, zero cloud uploads.
 *
 * Supported independent controls:
 * - Skin Tone (0..100%), Skin Warmth (-100..+100), Skin Brighten/Darken (-100..+100)
 * - Beauty (0..100%): edge-preserving smoothing, pimple/acne/spot reduction, texture kept
 * - Skin Smoothness (0..100%): dedicated bilateral skin softening
 * - Face Brightness (0..100%): gentle skin-masked luminance lift with highlight guard
 * - Face Details (0..100%): multi-scale natural facial micro-detail & pore/lash clarity
 * - Eye Enhancement (0..100%): crisp iris/catchlight contrast within warm face context
 * - Teeth Whitening (0..100%): reduces yellow cast in bright tooth-like pixels inside lip context
 * - Dark Circle Removal (0..100%): softens under-eye shadow troughs & bluish cast
 * - Brightness, Contrast, Sharpness, Saturation, Warmth, Highlights, Shadows, Denoise
 */
class AdjustmentSession(
    source: Bitmap,
    maxWorkingEdge: Int? = null
) {
    val width: Int
    val height: Int
    private val count: Int
    private val basePixels: IntArray
    private val baseR: FloatArray
    private val baseG: FloatArray
    private val baseB: FloatArray
    private val baseLuma: FloatArray
    private val baseCb: FloatArray
    private val baseCr: FloatArray
    private val skinMask: FloatArray

    // User's own natural weighted skin chroma (never shifts complexion toward an arbitrary preset)
    private val hasSkinBaseline: Boolean
    private val skinBaselineCb: Float
    private val skinBaselineCr: Float

    // Lazy cached spatial filters so dragging sliders stays fast and responsive
    private var cachedSmoothR: FloatArray? = null
    private var cachedSmoothG: FloatArray? = null
    private var cachedSmoothB: FloatArray? = null
    private var cachedBlurLuma: FloatArray? = null
    private var cachedStrongBlurLuma: FloatArray? = null
    private var cachedWideBlurLuma: FloatArray? = null
    private var cachedWideBlurCb: FloatArray? = null
    private var cachedWideBlurCr: FloatArray? = null
    private var cachedWideSkinMask: FloatArray? = null

    init {
        val working = if (maxWorkingEdge != null && maxOf(source.width, source.height) > maxWorkingEdge) {
            val scale = maxWorkingEdge.toFloat() / maxOf(source.width, source.height).toFloat()
            val nw = (source.width * scale).roundToInt().coerceAtLeast(1)
            val nh = (source.height * scale).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(source, nw, nh, true)
        } else if (source.config != Bitmap.Config.ARGB_8888) {
            source.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            source
        }

        width = working.width
        height = working.height
        count = width * height
        basePixels = IntArray(count)
        working.getPixels(basePixels, 0, width, 0, 0, width, height)
        if (working !== source) working.recycle()

        baseR = FloatArray(count)
        baseG = FloatArray(count)
        baseB = FloatArray(count)
        baseLuma = FloatArray(count)
        baseCb = FloatArray(count)
        baseCr = FloatArray(count)
        skinMask = FloatArray(count)

        var cbSum = 0.0
        var crSum = 0.0
        var weightSum = 0.0

        for (i in 0 until count) {
            val c = basePixels[i]
            val r = ((c shr 16) and 0xFF).toFloat()
            val g = ((c shr 8) and 0xFF).toFloat()
            val b = (c and 0xFF).toFloat()
            baseR[i] = r
            baseG[i] = g
            baseB[i] = b
            val y = 0.299f * r + 0.587f * g + 0.114f * b
            baseLuma[i] = y

            val cb = 128f - 0.168736f * r - 0.331264f * g + 0.5f * b
            val cr = 128f + 0.5f * r - 0.418688f * g - 0.081312f * b
            baseCb[i] = cb
            baseCr[i] = cr
            val w = computeSkinWeight(y, cb, cr)
            skinMask[i] = w

            if (w > 0.35f) {
                cbSum += cb * w
                crSum += cr * w
                weightSum += w
            }
        }

        if (weightSum > 4.0) {
            hasSkinBaseline = true
            skinBaselineCb = (cbSum / weightSum).toFloat()
            skinBaselineCr = (crSum / weightSum).toFloat()
        } else {
            hasSkinBaseline = false
            skinBaselineCb = 108f
            skinBaselineCr = 149f
        }
    }

    fun render(adj: ManualAdjustments): Bitmap {
        if (adj.isIdentity) {
            return Bitmap.createBitmap(basePixels, width, height, Bitmap.Config.ARGB_8888)
        }

        val needsDenoiseOrSkin = adj.denoise > 0 ||
            adj.skinSmoothness > 0 ||
            adj.beauty > 0 ||
            adj.darkCircleRemoval > 0
        if (needsDenoiseOrSkin && cachedSmoothR == null) {
            ensureBilateralCache()
        }
        val smoothR = cachedSmoothR
        val smoothG = cachedSmoothG
        val smoothB = cachedSmoothB

        val needsFineBlur = adj.sharpness != 0 ||
            adj.beauty > 0 ||
            adj.faceDetails > 0 ||
            adj.eyeEnhancement > 0
        if (needsFineBlur && cachedBlurLuma == null) {
            cachedBlurLuma = separableBoxBlur(baseLuma, width, height, radius = 1)
            cachedStrongBlurLuma = separableBoxBlur(baseLuma, width, height, radius = 2)
        }
        val blurLuma = cachedBlurLuma
        val softBlurLuma = cachedStrongBlurLuma

        val needsWideBlur = adj.skinTone > 0 ||
            adj.beauty > 0 ||
            adj.faceDetails > 0 ||
            adj.eyeEnhancement > 0 ||
            adj.teethWhitening > 0 ||
            adj.darkCircleRemoval > 0
        if (needsWideBlur && cachedWideBlurLuma == null) {
            cachedWideBlurLuma = separableBoxBlur(baseLuma, width, height, radius = 5)
            cachedWideBlurCb = separableBoxBlur(baseCb, width, height, radius = 5)
            cachedWideBlurCr = separableBoxBlur(baseCr, width, height, radius = 5)
            cachedWideSkinMask = separableBoxBlur(skinMask, width, height, radius = 5)
        }
        val wideBlurLuma = cachedWideBlurLuma
        val wideBlurCb = cachedWideBlurCb
        val wideBlurCr = cachedWideBlurCr
        val wideSkinMask = cachedWideSkinMask

        // Normalized control factors
        val skinToneAmt = adj.skinTone / 100f
        val skinWarmthShift = adj.skinWarmth * 0.30f
        val skinBrightnessShift = adj.skinBrightness * 0.38f
        val faceBrightnessAmt = adj.faceBrightness / 100f
        val faceDetailsAmt = adj.faceDetails / 100f
        val eyeAmt = adj.eyeEnhancement / 100f
        val teethAmt = adj.teethWhitening / 100f
        val darkCircleAmt = adj.darkCircleRemoval / 100f
        val denoiseAmt = adj.denoise / 100f
        val skinAmt = adj.skinSmoothness / 100f
        val beautyAmt = adj.beauty / 100f

        val brightnessOffset = adj.brightness * 0.78f
        val contrastFactor = (1f + (adj.contrast / 100f) * 0.65f).coerceIn(0.35f, 1.85f)
        val satFactor = (1f + (adj.saturation / 100f)).coerceIn(0f, 2.2f)
        val warmthShift = adj.warmth * 0.36f
        val highlightsAmt = adj.highlights / 100f
        val shadowsAmt = adj.shadows / 100f
        val sharpnessAmt = adj.sharpness / 100f

        val outPixels = IntArray(count)
        for (i in 0 until count) {
            val alpha = basePixels[i] and 0xFF000000.toInt()
            var r = baseR[i]
            var g = baseG[i]
            var b = baseB[i]
            val origY = baseLuma[i]
            val origCb = baseCb[i]
            val origCr = baseCr[i]
            val mask = skinMask[i]
            val localSkinCtx = wideSkinMask?.get(i) ?: mask

            // 1. Edge-preserving Denoise + Skin Smoothness + Face Beauty base smoothing
            if (needsDenoiseOrSkin && smoothR != null && smoothG != null && smoothB != null) {
                val beautySmoothWeight = mask * (beautyAmt * 0.74f)
                val skinSmoothWeight = mask * (skinAmt * 0.88f)
                val globalDenoiseWeight = denoiseAmt * 0.75f
                val totalSmooth = maxOf(globalDenoiseWeight, maxOf(skinSmoothWeight, beautySmoothWeight))
                    .coerceIn(0f, 0.94f)
                if (totalSmooth > 0.001f) {
                    val inv = 1f - totalSmooth
                    r = r * inv + smoothR[i] * totalSmooth
                    g = g * inv + smoothG[i] * totalSmooth
                    b = b * inv + smoothB[i] * totalSmooth
                }
            }

            // 2. Skin Tone Control (100% independent, strictly preserves user's natural complexion)
            if (mask > 0.01f && (skinToneAmt > 0f || skinWarmthShift != 0f || skinBrightnessShift != 0f)) {
                if (skinToneAmt > 0f && wideBlurCb != null && wideBlurCr != null) {
                    val curY = 0.299f * r + 0.587f * g + 0.114f * b
                    var curCb = 128f - 0.168736f * r - 0.331264f * g + 0.5f * b
                    var curCr = 128f + 0.5f * r - 0.418688f * g - 0.081312f * b

                    val localEvenWeight = (mask * skinToneAmt * 0.55f).coerceIn(0f, 0.65f)
                    curCb += (wideBlurCb[i] - curCb) * localEvenWeight
                    curCr += (wideBlurCr[i] - curCr) * localEvenWeight

                    if (hasSkinBaseline) {
                        val cbDev = curCb - skinBaselineCb
                        val crDev = curCr - skinBaselineCr
                        val castStrength = (mask * skinToneAmt * 0.38f).coerceIn(0f, 0.45f)
                        if (abs(cbDev) > 3f) curCb -= (cbDev - cbDev.coerceIn(-3f, 3f)) * castStrength
                        if (abs(crDev) > 3f) curCr -= (crDev - crDev.coerceIn(-3f, 3f)) * castStrength
                    }

                    r = curY + 1.402f * (curCr - 128f)
                    g = curY - 0.344136f * (curCb - 128f) - 0.714136f * (curCr - 128f)
                    b = curY + 1.772f * (curCb - 128f)
                }

                if (skinWarmthShift != 0f) {
                    val ws = mask * skinWarmthShift
                    r += ws
                    g += ws * 0.16f
                    b -= ws
                }

                if (skinBrightnessShift != 0f) {
                    val curY = (0.299f * r + 0.587f * g + 0.114f * b).coerceIn(0f, 255f)
                    val highlightGuard = if (skinBrightnessShift > 0f) {
                        (1f - (curY / 255f) * 0.45f).coerceIn(0.45f, 1f)
                    } else {
                        (0.55f + (curY / 255f) * 0.45f).coerceIn(0.55f, 1f)
                    }
                    val deltaY = mask * skinBrightnessShift * highlightGuard
                    r += deltaY
                    g += deltaY
                    b += deltaY
                }
            }

            // 3. Face Beauty Bar (natural texture kept, pimple/acne/spot reduction, subtle glow)
            if (beautyAmt > 0f && blurLuma != null && wideBlurLuma != null && wideBlurCb != null && wideBlurCr != null) {
                val wideL = wideBlurLuma[i]

                if (mask > 0.02f) {
                    // 3a. Preserve realistic skin micro-texture so smoothed skin never looks plastic
                    val fineTex = (origY - blurLuma[i]).coerceIn(-10f, 10f)
                    val texPreserve = mask * (0.36f - 0.12f * beautyAmt).coerceAtLeast(0.18f) * beautyAmt
                    val texAdd = fineTex * texPreserve
                    r += texAdd
                    g += texAdd
                    b += texAdd

                    // 3b. Pimple, acne & minor spot reduction (skips sharp dark eyes, lashes & beard)
                    if (origY > 56f) {
                        val smoothL = if (smoothR != null && smoothG != null && smoothB != null) {
                            0.299f * smoothR[i] + 0.587f * smoothG[i] + 0.114f * smoothB[i]
                        } else {
                            origY
                        }
                        val edgeMag = abs(origY - smoothL)
                        val localDark = wideL - origY

                        // Dark minor spot attenuation (gentle; dedicated Dark Circle slider handles stronger lift)
                        if (localDark in 5f..36f && edgeMag < 34f && mask > 0.2f) {
                            val spotFactor = ((localDark - 5f) / 18f).coerceIn(0f, 1f) *
                                (1f - ((localDark - 24f) / 14f).coerceIn(0f, 1f))
                            val lift = (spotFactor * mask * beautyAmt * 14f).coerceAtMost(14f)
                            r += lift * 1.03f
                            g += lift * 0.99f
                            b += lift * 0.95f
                        }

                        // Reddish pimple/acne blemish neutralization relative to local surrounding skin
                        val localRedSpike = origCr - wideBlurCr[i]
                        if (localRedSpike > 3.8f && edgeMag < 38f && mask > 0.2f) {
                            val spotWeight = (((localRedSpike - 3.8f) / 12f).coerceIn(0f, 1f) * mask * beautyAmt * 0.72f)
                            val targetR = wideL + 1.402f * (wideBlurCr[i] - 128f)
                            val targetG = wideL - 0.344136f * (wideBlurCb[i] - 128f) - 0.714136f * (wideBlurCr[i] - 128f)
                            val targetB = wideL + 1.772f * (wideBlurCb[i] - 128f)
                            r = r * (1f - spotWeight) + targetR * spotWeight
                            g = g * (1f - spotWeight) + targetG * spotWeight
                            b = b * (1f - spotWeight) + targetB * spotWeight
                        }
                    }

                    val radiance = mask * beautyAmt * 8f
                    r += radiance * 1.04f
                    g += radiance * 0.99f
                    b += radiance * 0.94f
                }

                // Subtle clarity on structural edges (eyes/brows/lips stay crisp, zero reshaping)
                val midDetail = (origY - blurLuma[i]).coerceIn(-16f, 16f)
                if (abs(midDetail) > 3.5f && mask < 0.6f) {
                    val clarityBoost = midDetail * beautyAmt * 0.22f
                    r += clarityBoost
                    g += clarityBoost
                    b += clarityBoost
                }
            }

            // 4. Dedicated Face Brightness (0..100%, natural skin-masked lift with highlight guard)
            if (faceBrightnessAmt > 0f && mask > 0.02f) {
                val curY = (0.299f * r + 0.587f * g + 0.114f * b).coerceIn(0f, 255f)
                val shoulder = (1f - (curY / 255f) * 0.52f).coerceIn(0.42f, 1f)
                val lift = mask * faceBrightnessAmt * 28f * shoulder
                r += lift
                g += lift
                b += lift
            }

            // 5. Dedicated Dark Circle Removal (0..100%, lifts soft under-eye shadow troughs & cool cast)
            if (darkCircleAmt > 0f && wideBlurLuma != null && wideBlurCb != null && wideBlurCr != null) {
                val localDark = wideBlurLuma[i] - origY
                if (mask > 0.12f && origY > 46f && localDark in 5f..48f) {
                    val smoothL = if (smoothR != null && smoothG != null && smoothB != null) {
                        0.299f * smoothR[i] + 0.587f * smoothG[i] + 0.114f * smoothB[i]
                    } else {
                        origY
                    }
                    val edgeMag = abs(origY - smoothL)
                    if (edgeMag < 38f) {
                        val troughWeight = ((localDark - 5f) / 18f).coerceIn(0f, 1f) *
                            (1f - ((localDark - 32f) / 18f).coerceIn(0f, 1f))
                        val dcWeight = (troughWeight * mask * darkCircleAmt).coerceIn(0f, 1f)
                        val lift = (dcWeight * 26f).coerceAtMost(26f)
                        r += lift * 1.05f
                        g += lift * 1.0f
                        b += lift * 0.90f

                        // Neutralize faint bluish/purple under-eye tint softly toward surrounding skin chroma
                        if (origCb > wideBlurCb[i] + 1.5f) {
                            val blueDelta = (origCb - wideBlurCb[i]) * dcWeight * 0.55f
                            b -= blueDelta * 1.4f
                            r += blueDelta * 0.35f
                        }
                    }
                }
            }

            // 6. Dedicated Face Details (0..100%, Remini-style natural micro-detail & feature clarity)
            if (faceDetailsAmt > 0f && blurLuma != null && wideBlurLuma != null) {
                val fine = origY - blurLuma[i]
                val coredFine = if (abs(fine) > 1.2f) fine.coerceIn(-20f, 20f) else 0f
                val broad = (origY - wideBlurLuma[i]).coerceIn(-14f, 14f)
                // Boosts real existing detail cleanly across face, brows, lashes & subtle pore structure
                val contextWeight = (0.35f + 0.65f * localSkinCtx.coerceIn(0f, 1f))
                val detailDelta = (coredFine * 1.05f + broad * 0.28f) * faceDetailsAmt * contextWeight
                r += detailDelta
                g += detailDelta
                b += detailDelta
            }

            // 7. Dedicated Eye Enhancement (0..100%, iris clarity, lash crispness & natural catchlight)
            if (eyeAmt > 0f && blurLuma != null && wideBlurLuma != null && localSkinCtx > 0.14f) {
                val chroma = hypot(origCb - 128f, origCr - 128f)
                val fine = origY - blurLuma[i]
                val isEyeRegion = mask < 0.72f || abs(origY - wideBlurLuma[i]) > 8f
                if (isEyeRegion) {
                    // Catchlight & sclera gentle brighten (bright low-saturation pixels inside face context)
                    if (origY > 152f && chroma < 30f && origY > wideBlurLuma[i] + 8f) {
                        val scleraW = ((origY - 152f) / 65f).coerceIn(0f, 1f) *
                            (1f - (chroma / 30f)).coerceIn(0f, 1f) *
                            eyeAmt * localSkinCtx.coerceIn(0.35f, 1f)
                        val boost = scleraW * 16f
                        r += boost * 0.96f
                        g += boost * 1.0f
                        b += boost * 1.06f
                    }
                    // Iris / pupil / lash micro-contrast & clarity (zero reshaping or enlarging)
                    if (origY < 138f && abs(fine) > 2.5f) {
                        val eyeDetail = fine.coerceIn(-22f, 22f) * eyeAmt * 0.85f * localSkinCtx.coerceIn(0.35f, 1f)
                        r += eyeDetail
                        g += eyeDetail
                        b += eyeDetail
                    }
                }
            }

            // 8. Dedicated Teeth Whitening (0..100%, bright neutral/yellowish teeth inside warm lip context)
            if (teethAmt > 0f && wideBlurCr != null) {
                val chroma = hypot(origCb - 128f, origCr - 128f)
                val warmFaceOrLipContext = wideBlurCr[i] > 140f && localSkinCtx > 0.12f
                val isToothCandidate = warmFaceOrLipContext &&
                    origY >= 120f &&
                    chroma <= 48f &&
                    origCr < 152f &&
                    baseR[i] >= baseB[i] - 4f
                if (isToothCandidate) {
                    val lumaW = ((origY - 120f) / 60f).coerceIn(0f, 1f)
                    val yellowFactor = ((origCr - origCb) + 18f) / 36f
                    val toothW = (lumaW * yellowFactor.coerceIn(0.25f, 1f) * teethAmt).coerceIn(0f, 1f)

                    // Gently reduce yellow cast by nudging Cb toward neutral & lifting luminance slightly
                    val curY = 0.299f * r + 0.587f * g + 0.114f * b
                    val shoulder = (1f - (curY / 255f) * 0.55f).coerceIn(0.35f, 1f)
                    val brightLift = toothW * 18f * shoulder
                    val yellowReduce = toothW * 14f
                    r = r + brightLift - yellowReduce * 0.18f
                    g = g + brightLift - yellowReduce * 0.08f
                    b = b + brightLift + yellowReduce * 0.85f
                }
            }

            // 9. Global Brightness
            if (brightnessOffset != 0f) {
                r += brightnessOffset
                g += brightnessOffset
                b += brightnessOffset
            }

            // 10. Global Highlights & Shadows
            if (highlightsAmt != 0f || shadowsAmt != 0f) {
                val curLuma = (0.299f * r + 0.587f * g + 0.114f * b).coerceIn(0f, 255f)
                var delta = 0f
                if (highlightsAmt != 0f && curLuma > 100f) {
                    val hw = ((curLuma - 100f) / 155f).toDouble().pow(1.5).toFloat()
                    delta += hw * highlightsAmt * 56f
                }
                if (shadowsAmt != 0f && curLuma < 155f) {
                    val sw = ((155f - curLuma) / 155f).toDouble().pow(1.5).toFloat()
                    delta += sw * shadowsAmt * 58f
                }
                r += delta
                g += delta
                b += delta
            }

            // 11. Global Contrast
            if (adj.contrast != 0) {
                r = (r - 128f) * contrastFactor + 128f
                g = (g - 128f) * contrastFactor + 128f
                b = (b - 128f) * contrastFactor + 128f
            }

            // 12. Global Warmth
            if (warmthShift != 0f) {
                r += warmthShift
                g += warmthShift * 0.18f
                b -= warmthShift
            }

            // 13. Global Saturation
            if (adj.saturation != 0) {
                val lum = 0.299f * r + 0.587f * g + 0.114f * b
                r = lum + (r - lum) * satFactor
                g = lum + (g - lum) * satFactor
                b = lum + (b - lum) * satFactor
            }

            // 14. Global Sharpness (-100 softens smoothly; +100 applies halo-limited unsharp mask)
            if (sharpnessAmt != 0f && blurLuma != null && softBlurLuma != null) {
                val sharpDelta = if (sharpnessAmt > 0f) {
                    val detail = (origY - blurLuma[i])
                    val cored = if (abs(detail) > 1.4f) detail else 0f
                    (cored * sharpnessAmt * 1.45f).coerceIn(-38f, 38f)
                } else {
                    val soften = (softBlurLuma[i] - origY)
                    soften * (-sharpnessAmt) * 0.85f
                }
                r += sharpDelta
                g += sharpDelta
                b += sharpDelta
            }

            val ri = r.roundToInt().coerceIn(0, 255)
            val gi = g.roundToInt().coerceIn(0, 255)
            val bi = b.roundToInt().coerceIn(0, 255)
            outPixels[i] = alpha or (ri shl 16) or (gi shl 8) or bi
        }

        return Bitmap.createBitmap(outPixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun ensureBilateralCache() {
        val sr = FloatArray(count)
        val sg = FloatArray(count)
        val sb = FloatArray(count)

        val sigmaRange = 22f
        val invTwoSigmaSq = 1f / (2f * sigmaRange * sigmaRange)
        val lut = FloatArray(256) { d -> exp(-(d * d) * invTwoSigmaSq) }

        val offsets = intArrayOf(-2, -1, 0, 1, 2)
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val idx = row + x
                val cLuma = baseLuma[idx]
                var wSum = 0f
                var rSum = 0f
                var gSum = 0f
                var bSum = 0f

                for (dy in offsets) {
                    val ny = (y + dy).coerceIn(0, height - 1)
                    val nRow = ny * width
                    val dySq = dy * dy
                    for (dx in offsets) {
                        val nx = (x + dx).coerceIn(0, width - 1)
                        val nIdx = nRow + nx
                        val spatial = when (dySq + dx * dx) {
                            0 -> 1.0f
                            1 -> 0.88f
                            2 -> 0.72f
                            4 -> 0.48f
                            5 -> 0.36f
                            else -> 0.22f
                        }
                        val diff = abs(baseLuma[nIdx] - cLuma).toInt().coerceAtMost(255)
                        val wt = spatial * lut[diff]
                        wSum += wt
                        rSum += baseR[nIdx] * wt
                        gSum += baseG[nIdx] * wt
                        bSum += baseB[nIdx] * wt
                    }
                }
                val invW = if (wSum > 0f) 1f / wSum else 1f
                sr[idx] = rSum * invW
                sg[idx] = gSum * invW
                sb[idx] = bSum * invW
            }
        }
        cachedSmoothR = sr
        cachedSmoothG = sg
        cachedSmoothB = sb
    }

    private fun computeSkinWeight(y: Float, cb: Float, cr: Float): Float {
        if (y < 42f) return 0f
        val cbWeight = smoothBand(cb, min = 74f, lowCore = 86f, highCore = 122f, max = 132f)
        val crWeight = smoothBand(cr, min = 128f, lowCore = 138f, highCore = 169f, max = 180f)
        val lumaWeight = ((y - 42f) / 36f).coerceIn(0f, 1f)
        return (cbWeight * crWeight * lumaWeight).coerceIn(0f, 1f)
    }

    private fun smoothBand(v: Float, min: Float, lowCore: Float, highCore: Float, max: Float): Float {
        return when {
            v <= min || v >= max -> 0f
            v in lowCore..highCore -> 1f
            v < lowCore -> (v - min) / (lowCore - min)
            else -> (max - v) / (max - highCore)
        }
    }

    private fun separableBoxBlur(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        val tmp = FloatArray(src.size)
        val dst = FloatArray(src.size)
        val invWindow = 1f / (radius * 2 + 1)

        for (y in 0 until h) {
            val row = y * w
            var sum = 0f
            for (k in -radius..radius) {
                sum += src[row + k.coerceIn(0, w - 1)]
            }
            tmp[row] = sum * invWindow
            for (x in 1 until w) {
                val addIdx = (x + radius).coerceAtMost(w - 1)
                val subIdx = (x - radius - 1).coerceAtLeast(0)
                sum += src[row + addIdx] - src[row + subIdx]
                tmp[row + x] = sum * invWindow
            }
        }

        for (x in 0 until w) {
            var sum = 0f
            for (k in -radius..radius) {
                sum += tmp[k.coerceIn(0, h - 1) * w + x]
            }
            dst[x] = sum * invWindow
            for (y in 1 until h) {
                val addRow = (y + radius).coerceAtMost(h - 1) * w
                val subRow = (y - radius - 1).coerceAtLeast(0) * w
                sum += tmp[addRow + x] - tmp[subRow + x]
                dst[y * w + x] = sum * invWindow
            }
        }
        return dst
    }

    companion object {
        fun applyOnce(source: Bitmap, adjustments: ManualAdjustments): Bitmap {
            if (adjustments.isIdentity) return source
            return AdjustmentSession(source, maxWorkingEdge = null).render(adjustments)
        }
    }
}
