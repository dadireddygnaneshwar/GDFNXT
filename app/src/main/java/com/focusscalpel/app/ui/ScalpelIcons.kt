package com.focusscalpel.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * In-house minimal ImageVector icons replacing material-icons-extended (saves several MB).
 */
object ScalpelIcons {

    val Shield: ImageVector by lazy {
        ImageVector.Builder("Shield", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.9f,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 2.5f)
                lineTo(4.5f, 5.8f)
                lineTo(4.5f, 11.5f)
                curveTo(4.5f, 16.4f, 7.7f, 20.4f, 12f, 21.8f)
                curveTo(16.3f, 20.4f, 19.5f, 16.4f, 19.5f, 11.5f)
                lineTo(19.5f, 5.8f)
                close()
            }
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(8.5f, 12.2f)
                lineTo(10.8f, 14.5f)
                lineTo(15.6f, 9.7f)
            }
        }.build()
    }

    val Scalpel: ImageVector by lazy {
        ImageVector.Builder("Scalpel", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(19.5f, 4.5f)
                lineTo(9.2f, 14.8f)
                lineTo(4.2f, 19.8f)
                lineTo(10.8f, 17.6f)
                lineTo(20.6f, 7.8f)
                close()
            }
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.6f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(13.2f, 10.8f)
                lineTo(15.6f, 13.2f)
            }
        }.build()
    }

    val Armor: ImageVector by lazy {
        ImageVector.Builder("Armor", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.9f,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(6f, 10.5f)
                horizontalLineTo(18f)
                verticalLineTo(20f)
                horizontalLineTo(6f)
                close()
            }
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(8.5f, 10.5f)
                verticalLineTo(7.5f)
                curveTo(8.5f, 5.1f, 10.1f, 3.8f, 12f, 3.8f)
                curveTo(13.9f, 3.8f, 15.5f, 5.1f, 15.5f, 7.5f)
                verticalLineTo(10.5f)
            }
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(12f, 14.2f)
                verticalLineTo(16.4f)
            }
        }.build()
    }

    val Log: ImageVector by lazy {
        ImageVector.Builder("Log", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(5f, 6.5f)
                horizontalLineTo(19f)
                moveTo(5f, 12f)
                horizontalLineTo(15.5f)
                moveTo(5f, 17.5f)
                horizontalLineTo(12f)
            }
        }.build()
    }

    val Check: ImageVector by lazy {
        ImageVector.Builder("Check", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(5f, 12.5f)
                lineTo(9.5f, 17f)
                lineTo(19f, 7.5f)
            }
        }.build()
    }

    val Warning: ImageVector by lazy {
        ImageVector.Builder("Warning", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.9f,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 3.8f)
                lineTo(20.5f, 19.2f)
                horizontalLineTo(3.5f)
                close()
            }
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(12f, 9.5f)
                verticalLineTo(13.8f)
                moveTo(12f, 16.5f)
                verticalLineTo(16.7f)
            }
        }.build()
    }

    val Plus: ImageVector by lazy {
        ImageVector.Builder("Plus", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(12f, 5f)
                verticalLineTo(19f)
                moveTo(5f, 12f)
                horizontalLineTo(19f)
            }
        }.build()
    }

    val Trash: ImageVector by lazy {
        ImageVector.Builder("Trash", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4.5f, 6.8f)
                horizontalLineTo(19.5f)
                moveTo(9f, 6.8f)
                verticalLineTo(4.5f)
                horizontalLineTo(15f)
                verticalLineTo(6.8f)
                moveTo(7f, 6.8f)
                lineTo(8f, 19.5f)
                horizontalLineTo(16f)
                lineTo(17f, 6.8f)
            }
        }.build()
    }

    val Key: ImageVector by lazy {
        ImageVector.Builder("Key", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(9.5f, 14.5f)
                curveTo(6.5f, 14.5f, 4.2f, 12.2f, 4.2f, 9.2f)
                curveTo(4.2f, 6.2f, 6.5f, 4f, 9.5f, 4f)
                curveTo(12.5f, 4f, 14.8f, 6.2f, 14.8f, 9.2f)
                curveTo(14.8f, 12.2f, 12.5f, 14.5f, 9.5f, 14.5f)
                close()
                moveTo(13.3f, 13f)
                lineTo(20f, 19.7f)
                moveTo(17.5f, 17.2f)
                lineTo(19.5f, 15.2f)
            }
        }.build()
    }
}
