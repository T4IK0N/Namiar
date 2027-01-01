package app.namiar.server

import app.namiar.protocol.Activity
import app.namiar.protocol.CircleDto
import app.namiar.protocol.LocationPoint
import app.namiar.protocol.MemberLocation
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.Dispatchers
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.greaterEq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.less
import org.jetbrains.exposed.sql.transactions.experimental.newSuspendedTransaction
import org.jetbrains.exposed.sql.transactions.transaction
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

object Users : Table("users") {
    val id = varchar("id", 36)
    val name = varchar("name", 64)
    val createdAt = long("created_at")
    override val primaryKey = PrimaryKey(id)
}

object Circles : Table("circles") {
    val id = varchar("id", 36)
    val name = varchar("name", 64)
    val inviteCode = varchar("invite_code", 12).uniqueIndex()
    val ownerId = varchar("owner_id", 36).nullable()
    override val primaryKey = PrimaryKey(id)
}

object Memberships : Table("memberships") {
    val userId = varchar("user_id", 36).index()
    val circleId = varchar("circle_id", 36).index()
    override val primaryKey = PrimaryKey(userId, circleId)
}

abstract class PointTable(name: String) : Table(name) {
    val ts = long("ts")
    val lat = double("lat")
    val lon = double("lon")
    val speed = float("speed")
    val bearing = float("bearing")
    val accuracy = float("accuracy")
    val battery = integer("battery")
    val activity = varchar("activity", 12)
}

object Locations : PointTable("locations") {
    val id = long("id").autoIncrement()
    val userId = varchar("user_id", 36)
    override val primaryKey = PrimaryKey(id)
    init { index(false, userId, ts) }
}

object LastLocations : PointTable("last_locations") {
    val userId = varchar("user_id", 36)
    override val primaryKey = PrimaryKey(userId)
}

object Presence : Table("presence") {
    val userId = varchar("user_id", 36)
    val seenAt = long("seen_at")
    val sharing = bool("sharing")
    override val primaryKey = PrimaryKey(userId)
}

object Db {
    fun init(url: String, user: String, password: String) {
        val ds = HikariDataSource(HikariConfig().apply {
            jdbcUrl = url
            username = user
            this.password = password
            maximumPoolSize = 4
            minimumIdle = 1
        })
        Database.connect(ds)
        transaction { SchemaUtils.createMissingTablesAndColumns(Users, Circles, Memberships, Locations, LastLocations, Presence) }
    }
}

private suspend fun <T> db(block: suspend org.jetbrains.exposed.sql.Transaction.() -> T): T =
    newSuspendedTransaction(Dispatchers.IO) { block() }

private fun pointFrom(r: ResultRow, t: PointTable) = LocationPoint(
    ts = r[t.ts], lat = r[t.lat], lon = r[t.lon], speed = r[t.speed], bearing = r[t.bearing],
    accuracy = r[t.accuracy], battery = r[t.battery],
    activity = runCatching { Activity.valueOf(r[t.activity]) }.getOrDefault(Activity.UNKNOWN),
)

object Repo {
    private val rnd = SecureRandom()
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val nameCache = ConcurrentHashMap<String, String>()

    private fun newCode() = (1..8).map { ALPHABET[rnd.nextInt(ALPHABET.length)] }.joinToString("")

    suspend fun createUser(name: String): String {
        val newId = UUID.randomUUID().toString()
        db { Users.insert { it[id] = newId; it[Users.name] = name; it[createdAt] = System.currentTimeMillis() } }
        nameCache[newId] = name
        return newId
    }

    suspend fun userExists(id: String): Boolean =
        db { !Users.selectAll().where { Users.id eq id }.empty() }

    suspend fun userName(id: String): String =
        nameCache[id] ?: db { Users.selectAll().where { Users.id eq id }.singleOrNull()?.get(Users.name) }
            ?.also { nameCache[id] = it } ?: "?"

    suspend fun createCircle(owner: String, name: String): CircleDto {
        val cid = UUID.randomUUID().toString()
        val code = newCode()
        db {
            Circles.insert { it[id] = cid; it[Circles.name] = name; it[inviteCode] = code; it[ownerId] = owner }
            Memberships.insert { it[userId] = owner; it[circleId] = cid }
        }
        return CircleDto(cid, name, code, owner)
    }

    suspend fun joinCircle(user: String, code: String): CircleDto? = db {
        val row = Circles.selectAll().where { Circles.inviteCode eq code.trim().uppercase() }.singleOrNull()
            ?: return@db null
        Memberships.insertIgnore { it[userId] = user; it[circleId] = row[Circles.id] }
        CircleDto(row[Circles.id], row[Circles.name], row[Circles.inviteCode], row[Circles.ownerId])
    }

    suspend fun circlesOf(user: String): List<CircleDto> = db {
        Memberships.join(Circles, JoinType.INNER, Memberships.circleId, Circles.id)
            .selectAll().where { Memberships.userId eq user }
            .map { CircleDto(it[Circles.id], it[Circles.name], it[Circles.inviteCode], it[Circles.ownerId]) }
    }

    suspend fun renameUser(id: String, name: String) {
        db { Users.update({ Users.id eq id }) { it[Users.name] = name } }
        nameCache[id] = name
    }

    /** false when [user] is not the creator of the circle **/
    suspend fun renameCircle(user: String, circle: String, name: String): Boolean = db {
        Circles.update({ (Circles.id eq circle) and (Circles.ownerId eq user) }) { it[Circles.name] = name } > 0
    }

    // the owner leaving hands the circle over to another member; an empty circle is deleted
    suspend fun leaveCircle(user: String, circle: String) = db {
        Memberships.deleteWhere { (userId eq user) and (circleId eq circle) }
        val next = Memberships.selectAll().where { Memberships.circleId eq circle }.firstOrNull()?.get(Memberships.userId)
        if (next == null) Circles.deleteWhere { id eq circle }
        else Circles.update({ (Circles.id eq circle) and (Circles.ownerId eq user) }) { it[ownerId] = next }
    }

    suspend fun isMember(user: String, circle: String): Boolean = db {
        !Memberships.selectAll().where { (Memberships.userId eq user) and (Memberships.circleId eq circle) }.empty()
    }

    suspend fun membersWithLast(circle: String): List<MemberLocation> = db {
        Memberships
            .join(Users, JoinType.INNER, Memberships.userId, Users.id)
            .join(LastLocations, JoinType.LEFT, Users.id, LastLocations.userId)
            .join(Presence, JoinType.LEFT, Users.id, Presence.userId)
            .selectAll().where { Memberships.circleId eq circle }
            .map(::memberFrom)
    }

    private fun memberFrom(r: ResultRow) = MemberLocation(
        userId = r[Users.id],
        name = r[Users.name],
        point = r.getOrNull(LastLocations.ts)?.let { pointFrom(r, LastLocations) },
        sharing = r.getOrNull(Presence.sharing) ?: true,
        seenAt = r.getOrNull(Presence.seenAt),
    )

    // records the contact and returns the fresh state for live viewers
    suspend fun touch(user: String, isSharing: Boolean): MemberLocation = db {
        Presence.upsert { it[userId] = user; it[seenAt] = System.currentTimeMillis(); it[sharing] = isSharing }
        Users.join(LastLocations, JoinType.LEFT, Users.id, LastLocations.userId)
            .join(Presence, JoinType.LEFT, Users.id, Presence.userId)
            .selectAll().where { Users.id eq user }.single().let(::memberFrom)
    }

    /** All other users with whom [user] shares any circle. **/
    suspend fun peersOf(user: String): Set<String> = db {
        val mine = Memberships.selectAll().where { Memberships.userId eq user }.map { it[Memberships.circleId] }
        if (mine.isEmpty()) emptySet()
        else Memberships.selectAll().where { Memberships.circleId inList mine }
            .map { it[Memberships.userId] }.filter { it != user }.toSet()
    }

    suspend fun saveLocations(user: String, points: List<LocationPoint>) = db {
        Locations.batchInsert(points) { p ->
            this[Locations.userId] = user
            this[Locations.ts] = p.ts; this[Locations.lat] = p.lat; this[Locations.lon] = p.lon
            this[Locations.speed] = p.speed; this[Locations.bearing] = p.bearing
            this[Locations.accuracy] = p.accuracy; this[Locations.battery] = p.battery
            this[Locations.activity] = p.activity.name
        }
        val newest = points.maxBy { it.ts }
        val existing = LastLocations.selectAll().where { LastLocations.userId eq user }.singleOrNull()?.get(LastLocations.ts)
        if (existing == null || newest.ts >= existing) {
            LastLocations.upsert {
                it[userId] = user
                it[ts] = newest.ts; it[lat] = newest.lat; it[lon] = newest.lon
                it[speed] = newest.speed; it[bearing] = newest.bearing
                it[accuracy] = newest.accuracy; it[battery] = newest.battery
                it[activity] = newest.activity.name
            }
        }
    }

    suspend fun history(user: String, since: Long): List<LocationPoint> = db {
        Locations.selectAll().where { (Locations.userId eq user) and (Locations.ts greaterEq since) }
            .orderBy(Locations.ts)
            .map { pointFrom(it, Locations) }
    }

    suspend fun deleteOlderThan(cutoff: Long) = db { Locations.deleteWhere { ts less cutoff } }
}