package io.github.boreddarkness.wearancs.wear

/**
 * Android allows only one outstanding GATT operation at a time, so every write
 * goes through this queue. Must be used from a single thread (the main looper).
 *
 * An operation returns `true` if it started and a callback will follow
 * (the callback then calls [onComplete]), or `false` if it failed to start.
 */
class GattOperationQueue {

    private val operations = ArrayDeque<() -> Boolean>()
    private var busy = false

    fun enqueue(operation: () -> Boolean) {
        operations.addLast(operation)
        if (!busy) runNext()
    }

    fun onComplete() {
        busy = false
        runNext()
    }

    fun clear() {
        operations.clear()
        busy = false
    }

    private fun runNext() {
        while (!busy) {
            val operation = operations.removeFirstOrNull() ?: return
            busy = operation()
        }
    }
}
