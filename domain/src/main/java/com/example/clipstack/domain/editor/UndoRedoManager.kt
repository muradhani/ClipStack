package com.example.clipstack.domain.editor

/**
 * Generic, framework-free undo / redo stack.
 *
 * Call [save] before every mutation that should be reversible.
 * [undo] and [redo] return the restored snapshot, or `null`
 * when the respective stack is empty.
 */
class UndoRedoManager<T> {

    private val undoStack = mutableListOf<T>()
    private val redoStack = mutableListOf<T>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun peekUndo(): T? = undoStack.lastOrNull()

    fun peekRedo(): T? = redoStack.lastOrNull()

    /** Push the current state before applying a change. */
    fun save(snapshot: T) {
        undoStack.add(snapshot)
        redoStack.clear()
    }

    /** Restore the previous state. [current] is pushed onto the redo stack. */
    fun undo(current: T): T? {
        if (undoStack.isEmpty()) return null
        redoStack.add(current)
        return undoStack.removeAt(undoStack.lastIndex)
    }

    /** Re-apply a previously undone state. [current] is pushed onto the undo stack. */
    fun redo(current: T): T? {
        if (redoStack.isEmpty()) return null
        undoStack.add(current)
        return redoStack.removeAt(redoStack.lastIndex)
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }
}
