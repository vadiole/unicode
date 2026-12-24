package vadiole.unicode.search

import vadiole.unicode.data.ShownChars

class SearchQueue {
    class Session internal constructor(val shown: ShownChars) {
        internal var bitsOf: IntArray? = null
        internal var bits: LongArray? = null
        internal var generation = 0
        internal var active: Request? = null
    }

    class Request internal constructor(
        val session: Session,
        val query: String,
        val limit: Int,
        val callback: (SearchResults) -> Unit,
    ) {
        internal val generation = session.generation
    }

    private val pending = ArrayList<Request>()
    private val active = ArrayList<Session>()

    val hasPending: Boolean
        get() = pending.isNotEmpty()

    fun session(shown: ShownChars = ShownChars()) = Session(shown)

    fun submit(session: Session, query: String, limit: Int, callback: (SearchResults) -> Unit): Request {
        session.generation++
        val request = Request(session, query, limit, callback)
        enqueue(request)
        if (session.active == null) active.add(session)
        session.active = request
        return request
    }

    fun cancel(session: Session) {
        session.generation++
        pending.removeAll { it.session === session }
        session.active = null
        active.remove(session)
    }

    fun take(): Request? = pending.removeLastOrNull()

    fun requeueActive() {
        for (session in active) enqueue(requireNotNull(session.active))
    }

    fun isCurrent(request: Request) = request.generation == request.session.generation

    private fun enqueue(request: Request) {
        pending.removeAll { it.session === request.session }
        pending.add(request)
    }
}
