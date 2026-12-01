package top.monkeyfans.music.ui.main

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

@Suppress("CheckReturnValue")
public val change_circle: ImageVector
    get() {
        if (_change_circle != null) {
            return _change_circle!!
        }
        _change_circle =
            ImageVector.Builder(
                name = "change_circle",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
                .apply {
                    path(
                        fill = SolidColor(Color.Black),
                        fillAlpha = 1f,
                        stroke = null,
                        strokeAlpha = 1f,
                        strokeLineWidth = 1f,
                        strokeLineCap = StrokeCap.Butt,
                        strokeLineJoin = StrokeJoin.Bevel,
                        strokeLineMiter = 1f,
                        pathFillType = PathFillType.Companion.NonZero,
                    ) {
                        moveTo(12.05f, 19f)
                        lineTo(14.9f, 16.18f)
                        lineTo(12.05f, 13.35f)
                        lineTo(11f, 14.4f)
                        lineToRelative(1.08f, 1.08f)
                        quadToRelative(-0.7f, 0.03f, -1.36f, -0.22f)
                        reflectiveQuadTo(9.53f, 14.48f)
                        quadTo(9.03f, 13.98f, 8.76f, 13.33f)
                        reflectiveQuadTo(8.5f, 12.02f)
                        quadToRelative(0f, -0.42f, 0.11f, -0.85f)
                        reflectiveQuadTo(8.93f, 10.35f)
                        lineTo(7.83f, 9.25f)
                        quadTo(7.4f, 9.88f, 7.2f, 10.58f)
                        reflectiveQuadTo(7f, 12f)
                        quadToRelative(0f, 0.95f, 0.38f, 1.88f)
                        reflectiveQuadToRelative(1.1f, 1.65f)
                        reflectiveQuadToRelative(1.63f, 1.09f)
                        reflectiveQuadTo(11.95f, 17f)
                        lineTo(11f, 17.95f)
                        lineTo(12.05f, 19f)
                        close()
                        moveToRelative(4.13f, -4.25f)
                        quadTo(16.6f, 14.13f, 16.8f, 13.43f)
                        quadTo(17f, 12.73f, 17f, 12f)
                        quadToRelative(0f, -0.95f, -0.36f, -1.89f)
                        quadTo(16.28f, 9.17f, 15.55f, 8.45f)
                        quadTo(14.83f, 7.72f, 13.91f, 7.38f)
                        quadTo(13f, 7.02f, 12.05f, 7.02f)
                        lineTo(13f, 6.05f)
                        lineTo(11.95f, 5f)
                        lineTo(9.1f, 7.82f)
                        lineToRelative(2.85f, 2.82f)
                        lineTo(13f, 9.6f)
                        lineTo(11.9f, 8.5f)
                        quadToRelative(0.68f, 0f, 1.38f, 0.26f)
                        reflectiveQuadToRelative(1.2f, 0.76f)
                        reflectiveQuadToRelative(0.76f, 1.15f)
                        reflectiveQuadToRelative(0.26f, 1.3f)
                        quadToRelative(0f, 0.42f, -0.11f, 0.85f)
                        reflectiveQuadToRelative(-0.31f, 0.82f)
                        lineToRelative(1.1f, 1.1f)
                        close()
                        moveTo(12f, 22f)
                        quadTo(9.93f, 22f, 8.1f, 21.21f)
                        quadTo(6.28f, 20.43f, 4.93f, 19.08f)
                        quadTo(3.58f, 17.73f, 2.79f, 15.9f)
                        reflectiveQuadTo(2f, 12f)
                        quadTo(2f, 9.92f, 2.79f, 8.1f)
                        quadTo(3.58f, 6.27f, 4.93f, 4.93f)
                        quadTo(6.28f, 3.57f, 8.1f, 2.79f)
                        quadTo(9.93f, 2f, 12f, 2f)
                        reflectiveQuadToRelative(3.9f, 0.79f)
                        reflectiveQuadToRelative(3.17f, 2.14f)
                        quadToRelative(1.35f, 1.35f, 2.14f, 3.17f)
                        quadTo(22f, 9.92f, 22f, 12f)
                        reflectiveQuadToRelative(-0.79f, 3.9f)
                        reflectiveQuadToRelative(-2.14f, 3.17f)
                        quadToRelative(-1.35f, 1.35f, -3.17f, 2.14f)
                        reflectiveQuadTo(12f, 22f)
                        close()
                        moveToRelative(0f, -2f)
                        quadToRelative(3.35f, 0f, 5.68f, -2.32f)
                        reflectiveQuadTo(20f, 12f)
                        reflectiveQuadTo(17.68f, 6.32f)
                        reflectiveQuadTo(12f, 4f)
                        reflectiveQuadTo(6.33f, 6.32f)
                        reflectiveQuadTo(4f, 12f)
                        reflectiveQuadToRelative(2.33f, 5.68f)
                        reflectiveQuadTo(12f, 20f)
                        close()
                        moveToRelative(0f, -8f)
                        close()
                    }
                }
                .build()
        return _change_circle!!
    }

private var _change_circle: ImageVector? = null
