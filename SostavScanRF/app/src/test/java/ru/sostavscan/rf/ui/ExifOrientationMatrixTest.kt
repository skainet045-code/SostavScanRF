package ru.sostavscan.rf.ui

import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExifOrientationMatrixTest {
    @Test
    fun mapsAllMirroredAndRotatedExifOrientations() {
        val cases = listOf(
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL to floatArrayOf(-1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f),
            ExifInterface.ORIENTATION_ROTATE_180 to floatArrayOf(-1f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 1f),
            ExifInterface.ORIENTATION_FLIP_VERTICAL to floatArrayOf(1f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 1f),
            ExifInterface.ORIENTATION_TRANSPOSE to floatArrayOf(0f, 1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f),
            ExifInterface.ORIENTATION_ROTATE_90 to floatArrayOf(0f, -1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f),
            ExifInterface.ORIENTATION_TRANSVERSE to floatArrayOf(0f, -1f, 0f, -1f, 0f, 0f, 0f, 0f, 1f),
            ExifInterface.ORIENTATION_ROTATE_270 to floatArrayOf(0f, 1f, 0f, -1f, 0f, 0f, 0f, 0f, 1f)
        )

        cases.forEach { (orientation, expected) ->
            assertArrayEquals(
                "Unexpected matrix for EXIF orientation $orientation",
                expected,
                exifOrientationMatrixValues(orientation),
                0f
            )
        }
    }

    @Test
    fun normalAndUnknownOrientationsNeedNoTransform() {
        assertNull(exifOrientationMatrixValues(ExifInterface.ORIENTATION_NORMAL))
        assertNull(exifOrientationMatrixValues(0))
        assertNull(exifOrientationMatrixValues(99))
    }
}
