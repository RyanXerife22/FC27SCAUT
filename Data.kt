package com.fc27.coach

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
@Entity
data class Club(
    @PrimaryKey val id: Int = 1,
    val name: String = "Meu Clube",
    val color: String = "#1E88E5",
    val budget: Long = 50_000_000,
    val wageBudget: Long = 2_000_000,
    val philosophy: String = "BALANCEADO", // JOVENS | BALANCEADO | VETERANOS
    val formation: String = "4-3-3",
    val season: Int = 1,
    val wins: Int = 0, val draws: Int = 0, val losses: Int = 0,
)

@Serializable
@Entity
data class Player(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val owned: Boolean = false, // true = meu elenco; false = base de mercado
    val name: String = "",
    val age: Int = 20,
    val pos: String = "ST",
    val altPos: String = "",
    val ovr: Int = 60,
    val pot: Int = 70,
    val foot: String = "D",
    val skillMoves: Int = 2,
    val weakFoot: Int = 3,
    val pac: Int = 60, val sho: Int = 60, val pas: Int = 60,
    val dri: Int = 60, val def: Int = 40, val phy: Int = 60,
    val playStyles: String = "",
    val value: Long = 0,
    val wage: Long = 0,
    val contract: Int = 2,
    val youth: Boolean = false,
    val loaned: Boolean = false,
    val shortlist: Boolean = false,
    val note: String = "",
    val goals: Int = 0, val assists: Int = 0, val matches: Int = 0,
    val avgRating: Double = 0.0,
)

@Serializable
@Entity(primaryKeys = ["playerId", "season"])
data class Evolution(
    val playerId: Long, val season: Int, val ovr: Int, val pot: Int, val attrs: String,
)

@Serializable
data class Backup(val club: Club?, val players: List<Player>, val evolution: List<Evolution>)

@Dao
interface AppDao {
    @Query("SELECT * FROM Club WHERE id=1") fun club(): Flow<Club?>
    @Query("SELECT COUNT(*) FROM Club") suspend fun hasClub(): Int
    @Upsert suspend fun saveClub(c: Club)
    @Query("SELECT * FROM Player") fun players(): Flow<List<Player>>
    @Query("SELECT * FROM Player") suspend fun allPlayers(): List<Player>
    @Query("SELECT COUNT(*) FROM Player") suspend fun count(): Int
    @Upsert suspend fun savePlayer(p: Player): Long
    @Upsert suspend fun savePlayers(p: List<Player>)
    @Delete suspend fun delete(p: Player)
    @Upsert suspend fun saveEvo(e: Evolution)
    @Query("SELECT * FROM Evolution WHERE playerId=:id ORDER BY season") fun evo(id: Long): Flow<List<Evolution>>
    @Query("SELECT * FROM Evolution") suspend fun allEvo(): List<Evolution>
    @Query("DELETE FROM Player") suspend fun clearPlayers()
    @Query("DELETE FROM Evolution") suspend fun clearEvo()
}

@Database(entities = [Club::class, Player::class, Evolution::class], version = 1, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): AppDao
    companion object {
        @Volatile private var I: AppDb? = null
        fun get(c: Context): AppDb = I ?: synchronized(this) {
            I ?: Room.databaseBuilder(c.applicationContext, AppDb::class.java, "fc27.db").build().also { I = it }
        }
    }
}

class VM(app: Application) : AndroidViewModel(app) {
    private val dao = AppDb.get(app).dao()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true; prettyPrint = true }

    val club = dao.club().stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val players = dao.players().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList<Player>())
    val toast = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch(Dispatchers.IO) {
            if (dao.hasClub() == 0) dao.saveClub(Club())
            if (dao.count() == 0) {
                val txt = getApplication<Application>().assets.open("sample_players.json").bufferedReader().readText()
                dao.savePlayers(json.decodeFromString<List<Player>>(txt).map { it.copy(id = 0, owned = false) })
            }
        }
    }

    fun evo(id: Long) = dao.evo(id)

    fun save(p: Player) = viewModelScope.launch(Dispatchers.IO) {
        val rid = dao.savePlayer(p)
        if (p.owned) {
            val pid = if (p.id != 0L) p.id else rid
            dao.saveEvo(Evolution(pid, club.value?.season ?: 1, p.ovr, p.pot, "${p.pac}/${p.sho}/${p.pas}/${p.dri}/${p.def}/${p.phy}"))
        }
    }

    fun delete(p: Player) = viewModelScope.launch(Dispatchers.IO) { dao.delete(p) }
    fun saveClub(c: Club) = viewModelScope.launch(Dispatchers.IO) { dao.saveClub(c) }

    fun hire(p: Player) = viewModelScope.launch(Dispatchers.IO) {
        val c = club.value ?: return@launch
        dao.saveClub(c.copy(budget = c.budget - p.value))
        save(p.copy(owned = true, shortlist = false, youth = p.age <= 21))
    }

    fun newSeason() = viewModelScope.launch(Dispatchers.IO) {
        val c = club.value ?: return@launch
        val owned = dao.allPlayers().filter { it.owned }
        owned.forEach { dao.saveEvo(Evolution(it.id, c.season, it.ovr, it.pot, "${it.pac}/${it.sho}/${it.pas}/${it.dri}/${it.def}/${it.phy}")) }
        dao.savePlayers(owned.map { it.copy(age = it.age + 1, contract = it.contract - 1, goals = 0, assists = 0, matches = 0, avgRating = 0.0) })
        dao.saveClub(c.copy(season = c.season + 1, wins = 0, draws = 0, losses = 0))
        toast.value = "Temporada ${c.season + 1} iniciada. Atualize os overalls após a evolução."
    }

    fun export(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val b = Backup(club.value, dao.allPlayers(), dao.allEvo())
        getApplication<Application>().contentResolver.openOutputStream(uri)?.use { it.write(json.encodeToString(b).toByteArray()) }
        toast.value = "Backup exportado."
    }

    fun import(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        runCatching {
            val txt = getApplication<Application>().contentResolver.openInputStream(uri)!!.bufferedReader().readText()
            val b = json.decodeFromString<Backup>(txt)
            dao.clearPlayers(); dao.clearEvo()
            b.club?.let { dao.saveClub(it) }
            dao.savePlayers(b.players); b.evolution.forEach { dao.saveEvo(it) }
            toast.value = "Backup restaurado."
        }.onFailure { toast.value = "Arquivo inválido." }
    }

    /** Importa/atualiza a base de jogadores (lista JSON de Player) como mercado. */
    fun importMarket(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        runCatching {
            val txt = getApplication<Application>().contentResolver.openInputStream(uri)!!.bufferedReader().readText()
            val list = json.decodeFromString<List<Player>>(txt).map { it.copy(id = 0, owned = false) }
            dao.savePlayers(list)
            toast.value = "${list.size} jogadores importados."
        }.onFailure { toast.value = "JSON inválido." }
    }
} app/src/main/java/com/fc27/coach/Data.kt
