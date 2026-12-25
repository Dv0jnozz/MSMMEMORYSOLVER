package com.msm.memorysolver.solver
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import com.msm.memorysolver.AppState
import com.msm.memorysolver.vision.GameBoardDetector
import com.msm.memorysolver.vision.MonsterRecognizer

/** Manual guided mode: the player taps; the app remembers cards and highlights the next target. */
class MemorySolver {
 private val detector=GameBoardDetector()
 private val recognizer=MonsterRecognizer()
 private val handler=Handler(Looper.getMainLooper())
 private val known=HashMap<Int,MonsterRecognizer.Signature>()
 private val matched=HashSet<Int>()
 private var boardKey=""
 private var suggestedIndex:Int?=null
 private var awaitingNextLevel=false
 private var lastFaceUpCount=0

 fun start() {
  if(AppState.running) return
  clearMemory(); boardKey=""; awaitingNextLevel=false
  AppState.level=1; AppState.pairsFound=0; AppState.cardsLeft=0
  clearTarget(); AppState.running=true
  AppState.log("Режим подсказок включён. Открой первую карточку сам.")
  handler.post(loop)
 }
 fun stop() {
  AppState.running=false; handler.removeCallbacks(loop); clearMemory()
  boardKey=""; awaitingNextLevel=false; clearTarget()
  AppState.log("Режим подсказок остановлен")
 }
 private val loop=object:Runnable {
  override fun run() {
   if(!AppState.running) return
   try { step() } catch(e:Exception) { AppState.log("Ошибка распознавания: ${e.message}") }
   if(AppState.running) handler.postDelayed(this,220)
  }
 }
 private fun step() {
  val frame=AppState.frameSnapshot() ?: run { AppState.log("Нет кадра экрана — проверь разрешение захвата"); return }
  try { stepWithFrame(frame) } finally { if(!frame.isRecycled) frame.recycle() }
 }
 private fun stepWithFrame(frame:Bitmap) {
  val board=detector.detect(frame) ?: run { clearTarget(); AppState.log("Не вижу поле. Покажи игровое поле целиком и подожди…"); return }
  val key="${board.columns}x${board.rows}:${board.cards.size}"
  if(key!=boardKey) {
   if(awaitingNextLevel && boardKey.isNotEmpty()) {
    AppState.level=(AppState.level+1).coerceAtMost(9); AppState.pairsFound=0
    clearMemory(); awaitingNextLevel=false
    AppState.log("Новое поле: уровень ${AppState.level}/9. Открой любую карточку.")
   } else if(boardKey.isEmpty()) AppState.log("Поле найдено: ${board.cards.size} карточек. Открой любую карточку.")
   else { clearMemory(); AppState.log("Раскладка изменилась. Запоминаю новое поле.") }
   boardKey=key
  }
  val cards=board.cards
  val valid=cards.map { it.index }.toSet()
  val faceUp=cards.filter { it.faceUp && it.index !in matched }
  faceUp.forEach { card ->
   val sig=recognizer.signature(frame,card.bounds) ?: return@forEach
   known.remove(card.index)?.release()
   known[card.index]=sig
  }
  AppState.cardsLeft=(cards.size-matched.size).coerceAtLeast(0)
  if(faceUp.size>=2) {
   val a=faceUp[0].index; val b=faceUp[1].index
   val sa=known[a]; val sb=known[b]
   if(sa!=null && sb!=null && recognizer.similar(sa,sb)) {
    matched.add(a); matched.add(b); AppState.pairsFound=matched.size/2
    AppState.log("Совпадение! Запомнил пару в позициях ${a+1} и ${b+1}.")
   } else AppState.log("Запомнил обе открытые карточки. Жду, пока они закроются…")
   suggestedIndex=null; clearTarget(); lastFaceUpCount=faceUp.size
   if(matched.size>=cards.size && AppState.level<9) { awaitingNextLevel=true; AppState.log("Уровень пройден. Жду следующую раскладку…") }
   return
  }
  if(faceUp.size==1) {
   val visible=faceUp[0].index
   val mate=findMate(visible,valid)
   val next=mate ?: cards.firstOrNull { it.index!=visible && it.index !in matched && it.index !in known }?.index
    ?: cards.firstOrNull { it.index!=visible && it.index !in matched }?.index
   if(next!=null) {
    showTarget(cards.first { it.index==next })
    if(suggestedIndex!=next) AppState.log(if(mate!=null) "Я запомнил эту пару! Нажми на подсвеченную карточку №${next+1}." else "Открой подсвеченную карточку №${next+1}.")
    suggestedIndex=next
   } else clearTarget()
   lastFaceUpCount=1
   return
  }
  val available=cards.filter { it.index !in matched }
  if(available.isEmpty()) {
   clearTarget()
   if(AppState.level<9) { awaitingNextLevel=true; AppState.log("Все пары найдены. Жду новое поле…") }
   return
  }
  val pair=findPair(available.map { it.index })
  val next=pair?.first ?: available.firstOrNull { it.index !in known }?.index ?: available.first().index
  showTarget(cards.first { it.index==next })
  if(suggestedIndex!=next || lastFaceUpCount!=0) AppState.log("Подсказка: нажми на подсвеченную карточку №${next+1}.")
  suggestedIndex=next; lastFaceUpCount=0
 }
 private fun findMate(index:Int,valid:Set<Int>):Int? {
  val sig=known[index] ?: return null
  return known.entries.firstOrNull { (other,candidate)-> other!=index && other in valid && other !in matched && recognizer.similar(sig,candidate) }?.key
 }
 private fun findPair(ids:List<Int>):Pair<Int,Int>? {
  for(i in ids.indices) for(j in i+1 until ids.size) {
   val a=ids[i]; val b=ids[j]; val sa=known[a]; val sb=known[b]
   if(sa!=null && sb!=null && recognizer.similar(sa,sb)) return a to b
  }
  return null
 }
 private fun showTarget(card:GameBoardDetector.Card) {
  AppState.targetX=card.center.x.toFloat(); AppState.targetY=card.center.y.toFloat()
 }
 private fun clearTarget() { AppState.targetX=-1f; AppState.targetY=-1f; AppState.targetLabel="" }
 private fun clearMemory() {
  known.values.forEach { it.release() }; known.clear(); matched.clear()
  suggestedIndex=null; lastFaceUpCount=0
 }
}