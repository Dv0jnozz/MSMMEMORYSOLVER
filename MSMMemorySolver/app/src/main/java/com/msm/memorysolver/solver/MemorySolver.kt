package com.msm.memorysolver.solver

import android.graphics.Color
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import com.msm.memorysolver.AppState
import com.msm.memorysolver.vision.GameBoardDetector
import com.msm.memorysolver.vision.MonsterRecognizer

/**
 * Passive pair-memory mode.
 * It only observes screen changes. It never injects taps or touch events.
 * Nothing is drawn for an unknown card. Both positions are marked only after
 * a second, visually matching card has been recognized.
 */
class MemorySolver {
    private data class SeenCard(
        val position: Int,
        val bounds: RectF,
        val signature: MonsterRecognizer.Signature,
        var paired: Boolean = false
    )

    private val detector = GameBoardDetector()
    private val recognizer = MonsterRecognizer()
    private val handler = Handler(Looper.getMainLooper())
    private val seenCards = ArrayList<SeenCard>()
    private val seenAtPosition = HashMap<Int, SeenCard>()
    private val faceUpLastFrame = HashSet<Int>()
    private val pairedPositions = HashMap<Int, RectF>()
    private var boardGeometry = ""
    private var lastStatus = ""

    fun start() {
        if (AppState.running) return
        clearMemory()
        detector.reset()
        boardGeometry = ""
        AppState.markers = emptyList()
        AppState.running = true
        AppState.level = 1
        AppState.pairsFound = 0
        AppState.cardsLeft = 0
        AppState.log("Наблюдение включено. Открывай карточки сам — метка появится только при совпадении.")
        handler.post(loop)
    }

    fun stop() {
        AppState.running = false
        handler.removeCallbacks(loop)
        AppState.markers = emptyList()
        clearMemory()
        detector.reset()
        boardGeometry = ""
        AppState.log("Наблюдение остановлено. Нажатия не выполнялись.")
    }

    private val loop = object : Runnable {
        override fun run() {
            if (!AppState.running) return
            try {
                observeFrame()
            } catch (e: Exception) {
                setStatus("Ошибка распознавания: ${e.message}")
            }
            if (AppState.running) handler.postDelayed(this, 220)
        }
    }

    private fun observeFrame() {
        val frame = AppState.frameSnapshot() ?: run {
            setStatus("Нет кадра экрана — проверь разрешение захвата")
            return
        }
        try {
            val board = detector.detect(frame) ?: run {
                setStatus("Ищу игровое поле…")
                return
            }

            val geometry = board.cards.joinToString("|") {
                "${it.bounds.x},${it.bounds.y},${it.bounds.width},${it.bounds.height}"
            }
            if (boardGeometry.isNotEmpty() && geometry != boardGeometry) {
                clearMemory()
                AppState.markers = emptyList()
                AppState.level = (AppState.level + 1).coerceAtMost(9)
                setStatus("Новая раскладка. Запоминаю пары заново.")
            }
            boardGeometry = geometry

            val currentlyFaceUp = board.cards.filter { it.faceUp }.map { it.index }.toHashSet()

            // A card is considered newly opened only on a face-down -> face-up transition.
            for (card in board.cards) {
                if (!card.faceUp || card.index in faceUpLastFrame) continue

                val signature = recognizer.signature(frame, card.bounds) ?: continue
                val oldAtPosition = seenAtPosition[card.index]

                // Re-opening the same card is not a new observation.
                if (oldAtPosition != null && recognizer.similar(oldAtPosition.signature, signature)) {
                    signature.release()
                    continue
                }

                // If this slot now contains a different image, forget its old unpaired observation.
                if (oldAtPosition != null) {
                    seenCards.remove(oldAtPosition)
                    seenAtPosition.remove(card.index)
                    pairedPositions.remove(card.index)
                    oldAtPosition.signature.release()
                }

                val match = seenCards.firstOrNull { previous ->
                    !previous.paired &&
                        previous.position != card.index &&
                        recognizer.similar(previous.signature, signature)
                }

                if (match != null) {
                    // Confirmed pair: only now draw the same green mark on both cards.
                    match.paired = true
                    val currentBounds = RectF(
                        card.bounds.x.toFloat(),
                        card.bounds.y.toFloat(),
                        (card.bounds.x + card.bounds.width).toFloat(),
                        (card.bounds.y + card.bounds.height).toFloat()
                    )
                    pairedPositions[match.position] = RectF(match.bounds)
                    pairedPositions[card.index] = currentBounds
                    signature.release()
                    AppState.pairsFound = pairedPositions.size / 2
                    setStatus("Совпадение найдено! Обе карточки отмечены зелёным.")
                } else {
                    val bounds = RectF(
                        card.bounds.x.toFloat(),
                        card.bounds.y.toFloat(),
                        (card.bounds.x + card.bounds.width).toFloat(),
                        (card.bounds.y + card.bounds.height).toFloat()
                    )
                    val seen = SeenCard(card.index, bounds, signature)
                    seenCards.add(seen)
                    seenAtPosition[card.index] = seen
                }
            }

            faceUpLastFrame.clear()
            faceUpLastFrame.addAll(currentlyFaceUp)

            AppState.markers = pairedPositions.map { (position, bounds) ->
                AppState.CardMarker(RectF(bounds), Color.GREEN, "ПАРА")
            }
            AppState.cardsLeft = (board.cards.size - seenAtPosition.size).coerceAtLeast(0)
            if (pairedPositions.isEmpty()) {
                setStatus("Запомнил открытые карточки: ${seenCards.size}. Пока совпадений нет — подсветки нет.")
            } else {
                setStatus("Найдено пар: ${pairedPositions.size / 2}. Остальные карточки запоминаю без меток.")
            }
        } finally {
            if (!frame.isRecycled) frame.recycle()
        }
    }

    private fun setStatus(message: String) {
        if (message != lastStatus) {
            lastStatus = message
            AppState.log(message)
        }
    }

    private fun clearMemory() {
        seenCards.forEach { it.signature.release() }
        seenCards.clear()
        seenAtPosition.clear()
        faceUpLastFrame.clear()
        pairedPositions.clear()
        AppState.pairsFound = 0
    }
}
