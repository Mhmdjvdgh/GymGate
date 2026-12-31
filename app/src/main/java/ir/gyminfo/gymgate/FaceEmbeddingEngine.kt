package ir.gyminfo.gymgate

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import com.google.mlkit.vision.face.Face
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.channels.FileChannel
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class FaceEmbeddingEngine(assets: AssetManager) : AutoCloseable {
    private val interpreter: Interpreter

    init {
        val descriptor = assets.openFd(MODEL_FILE)
        val model = FileInputStream(descriptor.fileDescriptor).channel.map(
            FileChannel.MapMode.READ_ONLY, descriptor.startOffset, descriptor.declaredLength
        )
        descriptor.close()
        interpreter = Interpreter(model, Interpreter.Options().setNumThreads(2))
        val shape = interpreter.getInputTensor(0).shape()
        require(shape.contentEquals(intArrayOf(1, INPUT_SIZE, INPUT_SIZE, 3))) {
            "Unexpected face model input: ${shape.contentToString()}"
        }
    }

    fun createEmbedding(bitmap: Bitmap, face: Face): FloatArray {
        val crop = alignedFaceCrop(bitmap, face)
        val resized = Bitmap.createScaledBitmap(crop, INPUT_SIZE, INPUT_SIZE, true)
        val input = Array(1) { Array(INPUT_SIZE) { Array(INPUT_SIZE) { FloatArray(3) } } }
        val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
        resized.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
        var index = 0
        for (y in 0 until INPUT_SIZE) {
            for (x in 0 until INPUT_SIZE) {
                val color = pixels[index++]
                input[0][y][x][0] = (((color shr 16) and 0xFF) / 127.5f) - 1f
                input[0][y][x][1] = (((color shr 8) and 0xFF) / 127.5f) - 1f
                input[0][y][x][2] = ((color and 0xFF) / 127.5f) - 1f
            }
        }
        val output = Array(1) { FloatArray(EMBEDDING_SIZE) }
        interpreter.run(input, output)
        val vector = output[0]
        val norm = sqrt(vector.sumOf { (it * it).toDouble() }).toFloat()
        require(norm > 1e-8f) { "Face model returned an empty embedding." }
        return FloatArray(vector.size) { vector[it] / norm }
    }

    private fun alignedFaceCrop(bitmap: Bitmap, face: Face): Bitmap {
        val box = face.boundingBox
        val side = (max(box.width(), box.height()) * 1.45f).toInt()
            .coerceIn(64, max(bitmap.width, bitmap.height))
        val left = box.centerX() - side / 2
        val top = box.centerY() - side / 2
        val source = Rect(
            left.coerceAtLeast(0), top.coerceAtLeast(0),
            (left + side).coerceAtMost(bitmap.width),
            (top + side).coerceAtMost(bitmap.height)
        )
        require(source.width() > 0 && source.height() > 0) { "Invalid face crop." }
        val square = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        Canvas(square).drawBitmap(bitmap, source, Rect(0, 0, side, side), Paint(Paint.FILTER_BITMAP_FLAG))
        val roll = -face.headEulerAngleZ
        if (kotlin.math.abs(roll) < 1.0f) return square
        val matrix = Matrix().apply { postRotate(roll, side / 2f, side / 2f) }
        val rotated = Bitmap.createBitmap(square, 0, 0, side, side, matrix, true)
        val cropSize = min(side, min(rotated.width, rotated.height))
        return Bitmap.createBitmap(
            rotated, max(0, (rotated.width - cropSize) / 2),
            max(0, (rotated.height - cropSize) / 2), cropSize, cropSize
        )
    }

    override fun close() = interpreter.close()

    companion object {
        private const val MODEL_FILE = "intel0095_float32.tflite"
        private const val INPUT_SIZE = 128
        private const val EMBEDDING_SIZE = 256
    }
}
