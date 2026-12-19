package com.example.ui.visualizer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.DepthMaterial
import com.example.model.FireOrigin
import com.example.model.SandBassPulseMode
import com.example.model.VisualizerConfig
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun EngineInfoButton(
    title: String,
    description: String,
    testTag: String,
    onShowInfo: (String, String) -> Unit
) {
    IconButton(
        onClick = { onShowInfo(title, description) },
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .testTag(testTag)
    ) {
        Icon(
            imageVector = Icons.Outlined.Info,
            contentDescription = "Info about $title",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DepthStageSettingsSection(
    config: VisualizerConfig,
    onUpdateConfig: ((VisualizerConfig) -> VisualizerConfig) -> Unit,
    onRecalibrateTilt: () -> Unit = { DepthTiltController.requestRecalibrate() },
    onResetSand: () -> Unit = { DepthTiltController.requestResetSand() },
    sliderTagPrefix: String = "",
    materialTagPrefix: String = "sheet_",
    compactEngineStyle: Boolean = false,
    onShowInfo: ((String, String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var localInfo by remember { mutableStateOf<Pair<String, String>?>(null) }
    val dispatchInfo: (String, String) -> Unit = { title, desc ->
        if (onShowInfo != null) {
            onShowInfo(title, desc)
        } else {
            localInfo = title to desc
        }
    }

    localInfo?.let { (title, desc) ->
        AlertDialog(
            onDismissRequest = { localInfo = null },
            title = { Text(title) },
            text = { Text(desc) },
            confirmButton = {
                TextButton(onClick = { localInfo = null }) {
                    Text("OK")
                }
            }
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Tilt Calibration",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    if (compactEngineStyle) {
                        EngineInfoButton(
                            title = "Tilt Calibration",
                            description = "Set your current holding angle as level.",
                            testTag = "${sliderTagPrefix}info_tilt_calibration",
                            onShowInfo = dispatchInfo
                        )
                    }
                }
                if (!compactEngineStyle) {
                    Text(
                        text = "Set your current holding angle as level",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            FilledTonalButton(
                onClick = onRecalibrateTilt,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("${sliderTagPrefix}recalibrate_depth_button")
            ) {
                Icon(
                    imageVector = Icons.Default.CenterFocusStrong,
                    contentDescription = "Recalibrate tilt level",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("Recalibrate")
            }
        }

        DepthLabeledSlider(
            label = "Tilt Sensitivity",
            value = config.depthTiltSensitivity,
            valueText = "%.2fx".format(Locale.US, config.depthTiltSensitivity),
            range = 0.2f..2.5f,
            sliderTag = "${sliderTagPrefix}tilt_sensitivity_slider",
            narrowSlider = compactEngineStyle,
            infoDescription = if (compactEngineStyle) {
                "Controls how strongly phone tilt shifts parallax perspective and material gravity."
            } else null,
            infoTag = "${sliderTagPrefix}info_tilt_sensitivity",
            onShowInfo = dispatchInfo,
            onValueChange = { v ->
                onUpdateConfig { it.copy(depthTiltSensitivity = v.coerceIn(0.2f, 2.5f)) }
            }
        )

        DepthLabeledSlider(
            label = "Depth Strength",
            value = config.depthStrength,
            valueText = "${(config.depthStrength * 100f).roundToInt()}%",
            range = 0.0f..2.0f,
            sliderTag = "${sliderTagPrefix}depth_strength_slider",
            narrowSlider = compactEngineStyle,
            infoDescription = if (compactEngineStyle) {
                "Controls 3D relief extrusion depth across artwork regions (default 20%)."
            } else null,
            infoTag = "${sliderTagPrefix}info_depth_strength",
            onShowInfo = dispatchInfo,
            onValueChange = { v ->
                onUpdateConfig { it.copy(depthStrength = v.coerceIn(0.0f, 2.0f)) }
            }
        )

        DepthLabeledSlider(
            label = "Movement Amount",
            value = config.depthMovementAmount,
            valueText = "%.2fx".format(Locale.US, config.depthMovementAmount),
            range = 0.0f..2.0f,
            sliderTag = "${sliderTagPrefix}movement_amount_slider",
            narrowSlider = compactEngineStyle,
            infoDescription = if (compactEngineStyle) {
                "Scales automatic parallax camera sway amplitude."
            } else null,
            infoTag = "${sliderTagPrefix}info_movement_amount",
            onShowInfo = dispatchInfo,
            onValueChange = { v ->
                onUpdateConfig { it.copy(depthMovementAmount = v.coerceIn(0.0f, 2.0f)) }
            }
        )

        DepthLabeledSlider(
            label = "Movement Speed",
            value = config.depthMovementSpeed,
            valueText = "%.2fx".format(Locale.US, config.depthMovementSpeed),
            range = 0.2f..2.5f,
            sliderTag = "${sliderTagPrefix}movement_speed_slider",
            narrowSlider = compactEngineStyle,
            infoDescription = if (compactEngineStyle) {
                "Controls how quickly automatic ambient parallax sweeps oscillate."
            } else null,
            infoTag = "${sliderTagPrefix}info_movement_speed",
            onShowInfo = dispatchInfo,
            onValueChange = { v ->
                onUpdateConfig { it.copy(depthMovementSpeed = v.coerceIn(0.2f, 2.5f)) }
            }
        )

        if (config.activeStyle.isGaussianSplat) {
            val densityClamped = config.gaussianSplatDensity.coerceIn(0.60f, 1.40f)
            val approxSplats = (50_000f * densityClamped).roundToInt()
            DepthLabeledSlider(
                label = "Gaussian Splat Density",
                value = densityClamped,
                valueText = "${(densityClamped * 100f).roundToInt()}% (~${approxSplats / 1000}k)",
                range = 0.60f..1.40f,
                sliderTag = "${sliderTagPrefix}gaussian_splat_density_slider",
                narrowSlider = compactEngineStyle,
                infoDescription = if (compactEngineStyle) {
                    "Adjusts the number of 3D volumetric Gaussian splats rendered (60% to 140%)."
                } else null,
                infoTag = "${sliderTagPrefix}info_gaussian_density",
                onShowInfo = dispatchInfo,
                onValueChange = { v ->
                    onUpdateConfig { it.copy(gaussianSplatDensity = v.coerceIn(0.60f, 1.40f)) }
                }
            )
        }

        val allowedMaterials = if (config.activeStyle.isGaussianSplat) {
            listOf(DepthMaterial.SAND, DepthMaterial.SMOKE, DepthMaterial.NONE)
        } else {
            DepthMaterial.entries
        }
        val activeMat = if (config.depthMaterial in allowedMaterials) {
            config.depthMaterial
        } else {
            DepthMaterial.NONE
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = if (config.activeStyle.isGaussianSplat) "Edge Material (Sides Only)" else "Material",
                style = MaterialTheme.typography.bodyMedium
            )
            if (compactEngineStyle) {
                EngineInfoButton(
                    title = "Material Layer",
                    description = if (config.activeStyle.isGaussianSplat) {
                        "Separates sand or heavy smoke along the outer edges of the Gaussian 3D artwork."
                    } else {
                        "Selects an independent 3D physical overlay material over the artwork stage."
                    },
                    testTag = "${sliderTagPrefix}info_depth_material",
                    onShowInfo = dispatchInfo
                )
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            allowedMaterials.forEach { mat ->
                FilterChip(
                    selected = activeMat == mat,
                    onClick = { onUpdateConfig { it.copy(depthMaterial = mat) } },
                    label = { Text(mat.label, maxLines = 1) },
                    modifier = Modifier.testTag("${materialTagPrefix}depth_material_${mat.name}")
                )
            }
        }

        if (activeMat != DepthMaterial.NONE) {
            val matCfg = config.physicsFor(activeMat)
            DepthLabeledSlider(
                label = "Material Opacity",
                value = matCfg.opacity,
                valueText = "%.2f".format(Locale.US, matCfg.opacity),
                range = 0.0f..1.0f,
                sliderTag = "${sliderTagPrefix}material_opacity_slider",
                narrowSlider = compactEngineStyle,
                infoDescription = if (compactEngineStyle) {
                    "Sets visibility opacity for the active material independently."
                } else null,
                infoTag = "${sliderTagPrefix}info_material_opacity",
                onShowInfo = dispatchInfo,
                onValueChange = { v ->
                    val clamped = v.coerceIn(0.0f, 1.0f)
                    onUpdateConfig {
                        it.withMaterialPhysics(activeMat) { cur -> cur.copy(opacity = clamped) }
                            .copy(depthMaterialOpacity = clamped)
                    }
                }
            )

            if (activeMat == DepthMaterial.SAND) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Match Artwork Color",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (compactEngineStyle) {
                            EngineInfoButton(
                                title = "Match Artwork Color",
                                description = "Colors each sand grain from the artwork underneath while keeping individual grains visually distinct.",
                                testTag = "${sliderTagPrefix}info_sand_match_artwork",
                                onShowInfo = dispatchInfo
                            )
                        }
                    }
                    Switch(
                        checked = config.sandMatchArtworkColor,
                        onCheckedChange = { checked ->
                            onUpdateConfig { it.copy(sandMatchArtworkColor = checked) }
                        },
                        modifier = Modifier.testTag("${materialTagPrefix}sand_match_artwork_switch")
                    )
                }
            }

            if (activeMat == DepthMaterial.FIRE) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text("Fire Origin", style = MaterialTheme.typography.bodyMedium)
                    if (compactEngineStyle) {
                        EngineInfoButton(
                            title = "Fire Origin",
                            description = "Choose whether flames ignite slowly from the sides, upward from the top edge, or both.",
                            testTag = "${sliderTagPrefix}info_fire_origin",
                            onShowInfo = dispatchInfo
                        )
                    }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FireOrigin.entries.forEach { origin ->
                        FilterChip(
                            selected = config.fireOrigin == origin,
                            onClick = { onUpdateConfig { it.copy(fireOrigin = origin) } },
                            label = { Text(origin.label, maxLines = 1) },
                            modifier = Modifier.testTag("${materialTagPrefix}fire_origin_${origin.name}")
                        )
                    }
                }
            }

            val thicknessLabel = if (activeMat == DepthMaterial.SAND) {
                "Thickness (Friction)"
            } else {
                "Thickness (Viscosity)"
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${sliderTagPrefix}material_physics_card")
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${activeMat.label} Physics",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (activeMat == DepthMaterial.SAND) {
                            FilledTonalButton(
                                onClick = onResetSand,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("${sliderTagPrefix}reset_sand_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Reset sand",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Reset sand")
                            }
                        }
                    }

                    DepthLabeledSlider(
                        label = "Amount",
                        value = matCfg.amount,
                        valueText = "%.2fx".format(Locale.US, matCfg.amount),
                        range = 0.1f..1.5f,
                        sliderTag = "${sliderTagPrefix}material_amount_slider",
                        narrowSlider = compactEngineStyle,
                        infoDescription = if (compactEngineStyle) {
                            "Adjusts grain count or emission density for the active material."
                        } else null,
                        infoTag = "${sliderTagPrefix}info_material_amount",
                        onShowInfo = dispatchInfo,
                        onValueChange = { v ->
                            onUpdateConfig {
                                it.withMaterialPhysics(activeMat) { cur ->
                                    cur.copy(amount = v.coerceIn(0.1f, 1.5f))
                                }
                            }
                        }
                    )

                    DepthLabeledSlider(
                        label = "Weight (Gravity)",
                        value = matCfg.weight,
                        valueText = "%.2fx".format(Locale.US, matCfg.weight),
                        range = 0.2f..2.5f,
                        sliderTag = "${sliderTagPrefix}material_weight_slider",
                        narrowSlider = compactEngineStyle,
                        infoDescription = if (compactEngineStyle) {
                            "Scales gravitational pull and thermal/tilt responsiveness."
                        } else null,
                        infoTag = "${sliderTagPrefix}info_material_weight",
                        onShowInfo = dispatchInfo,
                        onValueChange = { v ->
                            onUpdateConfig {
                                it.withMaterialPhysics(activeMat) { cur ->
                                    cur.copy(weight = v.coerceIn(0.2f, 2.5f))
                                }
                            }
                        }
                    )

                    DepthLabeledSlider(
                        label = thicknessLabel,
                        value = matCfg.thickness,
                        valueText = "%.2fx".format(Locale.US, matCfg.thickness),
                        range = 0.2f..2.0f,
                        sliderTag = "${sliderTagPrefix}material_thickness_slider",
                        narrowSlider = compactEngineStyle,
                        infoDescription = if (compactEngineStyle) {
                            if (activeMat == DepthMaterial.SAND) {
                                "Controls grain surface friction and damping."
                            } else {
                                "Controls fluid viscosity and internal drag."
                            }
                        } else null,
                        infoTag = "${sliderTagPrefix}info_material_thickness",
                        onShowInfo = dispatchInfo,
                        onValueChange = { v ->
                            onUpdateConfig {
                                it.withMaterialPhysics(activeMat) { cur ->
                                    cur.copy(thickness = v.coerceIn(0.2f, 2.0f))
                                }
                            }
                        }
                    )

                    if (activeMat == DepthMaterial.SAND) {
                        val clampedSandSpeed = config.sandSpeed.coerceIn(0.0f, 2.0f)
                        DepthLabeledSlider(
                            label = "Sand Speed",
                            value = clampedSandSpeed,
                            valueText = if (clampedSandSpeed <= 0.005f) "Paused" else "%.2fx".format(Locale.US, clampedSandSpeed),
                            range = 0.0f..2.0f,
                            sliderTag = "${sliderTagPrefix}sand_speed_slider",
                            narrowSlider = compactEngineStyle,
                            infoDescription = if (compactEngineStyle) {
                                "Controls sand movement speed from 0x (frozen) to 2x."
                            } else null,
                            infoTag = "${sliderTagPrefix}info_sand_speed",
                            onShowInfo = dispatchInfo,
                            onValueChange = { v ->
                                onUpdateConfig { it.copy(sandSpeed = v.coerceIn(0.0f, 2.0f)) }
                            }
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "Pulse Move with Bass",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                if (compactEngineStyle) {
                                    EngineInfoButton(
                                        title = "Pulse Move with Bass",
                                        description = "Makes sand surge across the artwork on bass hits using your chosen motion style.",
                                        testTag = "${sliderTagPrefix}info_sand_bass_pulse",
                                        onShowInfo = dispatchInfo
                                    )
                                }
                            }
                            Switch(
                                checked = config.sandBassPulseEnabled,
                                onCheckedChange = { checked ->
                                    onUpdateConfig { it.copy(sandBassPulseEnabled = checked) }
                                },
                                modifier = Modifier.testTag("${materialTagPrefix}sand_bass_pulse_switch")
                            )
                        }

                        if (config.sandBassPulseEnabled) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                SandBassPulseMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = config.sandBassPulseMode == mode,
                                        onClick = { onUpdateConfig { it.copy(sandBassPulseMode = mode) } },
                                        label = { Text(mode.label, maxLines = 1) },
                                        modifier = Modifier.testTag("${materialTagPrefix}sand_bass_pulse_mode_${mode.name}")
                                    )
                                }
                            }
                            val clampedPulseStrength = config.sandBassPulseStrength.coerceIn(0.2f, 2.0f)
                            DepthLabeledSlider(
                                label = "Pulse Strength",
                                value = clampedPulseStrength,
                                valueText = "%.2fx".format(Locale.US, clampedPulseStrength),
                                range = 0.2f..2.0f,
                                sliderTag = "${sliderTagPrefix}sand_bass_pulse_strength_slider",
                                narrowSlider = compactEngineStyle,
                                infoDescription = if (compactEngineStyle) {
                                    "Adjusts how forcefully each bass hit moves the sand."
                                } else null,
                                infoTag = "${sliderTagPrefix}info_sand_bass_pulse_strength",
                                onShowInfo = dispatchInfo,
                                onValueChange = { v ->
                                    onUpdateConfig { it.copy(sandBassPulseStrength = v.coerceIn(0.2f, 2.0f)) }
                                }
                            )
                        }
                    }

                    if (activeMat != DepthMaterial.SAND) {
                        DepthLabeledSlider(
                            label = "Refill Speed",
                            value = matCfg.refillSpeed,
                            valueText = "%.2fx".format(Locale.US, matCfg.refillSpeed),
                            range = 0.0f..2.5f,
                            sliderTag = "${sliderTagPrefix}material_refill_speed_slider",
                            narrowSlider = compactEngineStyle,
                            infoDescription = if (compactEngineStyle) {
                                "Controls how quickly fresh fire or heavy smoke replenishes."
                            } else null,
                            infoTag = "${sliderTagPrefix}info_material_refill_speed",
                            onShowInfo = dispatchInfo,
                            onValueChange = { v ->
                                onUpdateConfig {
                                    it.withMaterialPhysics(activeMat) { cur ->
                                        cur.copy(refillSpeed = v.coerceIn(0.0f, 2.5f))
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DepthLabeledSlider(
    label: String,
    value: Float,
    valueText: String,
    range: ClosedFloatingPointRange<Float>,
    sliderTag: String,
    narrowSlider: Boolean = false,
    infoDescription: String? = null,
    infoTag: String? = null,
    onShowInfo: ((String, String) -> Unit)? = null,
    onValueChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Text(label, style = MaterialTheme.typography.bodyMedium)
                if (infoDescription != null && infoTag != null && onShowInfo != null) {
                    EngineInfoButton(
                        title = label,
                        description = infoDescription,
                        testTag = infoTag,
                        onShowInfo = onShowInfo
                    )
                }
            }
            Text(
                text = valueText,
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Slider(
                value = value,
                onValueChange = onValueChange,
                valueRange = range,
                modifier = Modifier
                    .fillMaxWidth(0.62f)
                    .testTag(sliderTag)
            )
        }
    }
}
