package vadiole.unicode.search

class SearchQueue {
    class Session internal constructor() {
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

    private val pending = ArrayDeque<Request>()
    private val active = ArrayList<Session>()

    val hasPending: Boolean
        get() = pending.isNotEmpty()

    fun session() = Session()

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

    fun take(): Request? = pending.removeFirstOrNull()

    fun requeueActive() {
        for (session in active) enqueue(requireNotNull(session.active))
    }

    fun isCurrent(request: Request) = request.generation == request.session.generation

    private fun enqueue(request: Request) {
        pending.removeAll { it.session === request.session }
        pending.addLast(request)
    }
}
