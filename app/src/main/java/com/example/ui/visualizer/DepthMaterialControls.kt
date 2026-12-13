package com.example.ui.visualizer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.DepthMaterial
import com.example.model.RefillAudioDriver
import com.example.model.VisualizerConfig
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DepthStageSettingsSection(
    config: VisualizerConfig,
    onUpdateConfig: ((VisualizerConfig) -> VisualizerConfig) -> Unit,
    onRecalibrateTilt: () -> Unit = { DepthTiltController.requestRecalibrate() },
    onResetSand: () -> Unit = { DepthTiltController.requestResetSand() },
    sliderTagPrefix: String = "",
    materialTagPrefix: String = "sheet_",
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = "Tilt Calibration",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "Set your current holding angle as level",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
            onValueChange = { v ->
                onUpdateConfig { it.copy(depthTiltSensitivity = v.coerceIn(0.2f, 2.5f)) }
            }
        )

        DepthLabeledSlider(
            label = "Depth Strength",
            value = config.depthStrength,
            valueText = "%.2fx".format(Locale.US, config.depthStrength),
            range = 0.0f..2.0f,
            sliderTag = "${sliderTagPrefix}depth_strength_slider",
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
            onValueChange = { v ->
                onUpdateConfig { it.copy(depthMovementSpeed = v.coerceIn(0.2f, 2.5f)) }
            }
        )

        if (config.activeStyle.isGaussianSplat) {
            val densityClamped = config.gaussianSplatDensity.coerceIn(0.2f, 1.0f)
            val approxSplats = (50_000f * densityClamped).roundToInt()
            DepthLabeledSlider(
                label = "Gaussian Splat Density",
                value = densityClamped,
                valueText = "${(densityClamped * 100f).roundToInt()}% (~${approxSplats / 1000}k)",
                range = 0.2f..1.0f,
                sliderTag = "${sliderTagPrefix}gaussian_splat_density_slider",
                onValueChange = { v ->
                    onUpdateConfig { it.copy(gaussianSplatDensity = v.coerceIn(0.2f, 1.0f)) }
                }
            )
            return@Column
        }

        Text("Material", style = MaterialTheme.typography.bodyMedium)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DepthMaterial.entries.forEach { mat ->
                FilterChip(
                    selected = config.depthMaterial == mat,
                    onClick = { onUpdateConfig { it.copy(depthMaterial = mat) } },
                    label = { Text(mat.label, maxLines = 1) },
                    modifier = Modifier.testTag("${materialTagPrefix}depth_material_${mat.name}")
                )
            }
        }

        val activeMat = config.depthMaterial
        if (activeMat != DepthMaterial.NONE) {
            DepthLabeledSlider(
                label = "Material Opacity",
                value = config.depthMaterialOpacity,
                valueText = "%.2f".format(Locale.US, config.depthMaterialOpacity),
                range = 0.0f..1.0f,
                sliderTag = "${sliderTagPrefix}material_opacity_slider",
                onValueChange = { v ->
                    onUpdateConfig { it.copy(depthMaterialOpacity = v.coerceIn(0.0f, 1.0f)) }
                }
            )
            val matCfg = config.physicsFor(activeMat)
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
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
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
                        onValueChange = { v ->
                            onUpdateConfig {
                                it.withMaterialPhysics(activeMat) { cur ->
                                    cur.copy(thickness = v.coerceIn(0.2f, 2.0f))
                                }
                            }
                        }
                    )

                    if (activeMat == DepthMaterial.WATER) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "Water Refraction",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "Bend background artwork beneath liquid waves",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = config.waterRefractionEnabled,
                                onCheckedChange = { checked ->
                                    onUpdateConfig { it.copy(waterRefractionEnabled = checked) }
                                },
                                modifier = Modifier.testTag("${sliderTagPrefix}water_refraction_switch")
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
                            onValueChange = { v ->
                                onUpdateConfig {
                                    it.withMaterialPhysics(activeMat) { cur ->
                                        cur.copy(refillSpeed = v.coerceIn(0.0f, 2.5f))
                                    }
                                }
                            }
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.GraphicEq,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Refill Audio Sync",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RefillAudioDriver.entries.forEach { driver ->
                                FilterChip(
                                    selected = matCfg.refillAudioDriver == driver,
                                    onClick = {
                                        onUpdateConfig {
                                            it.withMaterialPhysics(activeMat) { cur ->
                                                cur.copy(refillAudioDriver = driver)
                                            }
                                        }
                                    },
                                    label = { Text(driver.label, maxLines = 1) },
                                    modifier = Modifier.testTag("${sliderTagPrefix}refill_audio_${driver.name}")
                                )
                            }
                        }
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
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = valueText,
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.testTag(sliderTag)
        )
    }
}
