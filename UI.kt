package com.fc27.coach

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.text.KeyboardOptions
import androidx.core.content.FileProvider
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File

@Composable
fun Theme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(primary = Color(0xFF4FC3F7), secondary = Color(0xFF81C784),
        background = Color(0xFF0E1116), surface = Color(0xFF171B22), surfaceVariant = Color(0xFF222833)),
    content = content,
)

fun money(v: Long) = when {
    v >= 1_000_000 -> "€%.1fM".format(v / 1_000_000.0)
    v >= 1_000 -> "€${v / 1000}K"
    else -> "€$v"
}

@Composable
fun T(label: String, v: String, mod: Modifier = Modifier, kb: KeyboardType = KeyboardType.Text, on: (String) -> Unit) =
    OutlinedTextField(v, on, label = { Text(label, fontSize = 11.sp) }, modifier = mod, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = kb))

@Composable
fun N(label: String, v: Int, mod: Modifier = Modifier, on: (Int) -> Unit) =
    T(label, v.toString(), mod, KeyboardType.Number) { on(it.toIntOrNull() ?: 0) }

@Composable
fun App(vm: VM) {
    var tab by remember { mutableIntStateOf(0) }
    val club by vm.club.collectAsState()
    val players by vm.players.collectAsState()
    val toast by vm.toast.collectAsState()
    val host = remember { SnackbarHostState() }
    LaunchedEffect(toast) { toast?.let { host.showSnackbar(it); vm.toast.value = null } }
    val c = club ?: return
    val tabs = listOf("Elenco" to Icons.Default.Person, "Scout" to Icons.Default.Search, "Campo" to Icons.Default.Home,
        "Alertas" to Icons.Default.Warning, "Clube" to Icons.Default.Settings)
    Scaffold(
        snackbarHost = { SnackbarHost(host) },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, (l, ic) ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(ic, l) }, label = { Text(l, fontSize = 10.sp) })
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> SquadScreen(vm, players)
                1 -> ScoutScreen(vm, c, players)
                2 -> DepthScreen(c, players)
                3 -> AlertsScreen(c, players)
                else -> ClubScreen(vm, c)
            }
        }
    }
}

// ---------- ELENCO ----------
@Composable
fun SquadScreen(vm: VM, all: List<Player>) {
    val own = all.filter { it.owned }.sortedWith(compareBy({ it.pos }, { -it.ovr }))
    var edit by remember { mutableStateOf<Player?>(null) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp, 12.dp, 12.dp, 88.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("Elenco (${own.size})", fontSize = 22.sp, fontWeight = FontWeight.Bold) }
            items(own, key = { it.id }) { p ->
                val f = Logic.flag(p, all)
                Card(Modifier.fillMaxWidth().clickable { edit = p }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name, fontWeight = FontWeight.Bold)
                            Text("${p.pos} · ${p.age} anos · contrato ${p.contract}a${if (p.youth) " · BASE" else ""}", fontSize = 12.sp)
                            if (f != null) Text(f, fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
                        }
                        Text("${p.ovr}/${p.pot}", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        FloatingActionButton(onClick = { edit = Player(owned = true) }, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
            Icon(Icons.Default.Add, "Adicionar")
        }
    }
    edit?.let { Editor(vm, it, all) { edit = null } }
}

@Composable
fun Editor(vm: VM, init: Player, all: List<Player>, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var p by remember { mutableStateOf(init) }
    val evo by vm.evo(init.id).collectAsState(emptyList())
    var pending by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun ocr(img: InputImage) {
        busy = true
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(img)
            .addOnSuccessListener { busy = false; p = OcrParser.merge(p, it.text); vm.toast.value = "Leitura concluída: revise os campos." }
            .addOnFailureListener { busy = false; vm.toast.value = "Falha no OCR." }
    }
    val cam = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) pending?.let { ocr(InputImage.fromFilePath(ctx, it)) }
    }
    val gal = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) ocr(InputImage.fromFilePath(ctx, u))
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (init.id == 0L) "Novo jogador" else "Revisar jogador", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val f = File(ctx.cacheDir, "images").apply { mkdirs() }.let { File(it, "ocr_${System.currentTimeMillis()}.jpg") }
                        pending = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fp", f)
                        cam.launch(pending!!)
                    }) { Text("Câmera (OCR)") }
                    OutlinedButton(onClick = { gal.launch("image/*") }) { Text("Galeria (OCR)") }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                T("Nome", p.name, Modifier.fillMaxWidth()) { p = p.copy(name = it) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    N("Idade", p.age, Modifier.weight(1f)) { p = p.copy(age = it) }
                    T("Pos", p.pos, Modifier.weight(1f)) { p = p.copy(pos = it.uppercase()) }
                    T("Alt (CM,CDM)", p.altPos, Modifier.weight(1.4f)) { p = p.copy(altPos = it.uppercase()) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    N("GER", p.ovr, Modifier.weight(1f)) { p = p.copy(ovr = it) }
                    N("POT", p.pot, Modifier.weight(1f)) { p = p.copy(pot = it) }
                    T("Pé", p.foot, Modifier.weight(1f)) { p = p.copy(foot = it.uppercase()) }
                    N("Fintas", p.skillMoves, Modifier.weight(1f)) { p = p.copy(skillMoves = it) }
                    N("P.ruim", p.weakFoot, Modifier.weight(1f)) { p = p.copy(weakFoot = it) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    N("RIT", p.pac, Modifier.weight(1f)) { p = p.copy(pac = it) }
                    N("FIN", p.sho, Modifier.weight(1f)) { p = p.copy(sho = it) }
                    N("PAS", p.pas, Modifier.weight(1f)) { p = p.copy(pas = it) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    N("DRI", p.dri, Modifier.weight(1f)) { p = p.copy(dri = it) }
                    N("DEF", p.def, Modifier.weight(1f)) { p = p.copy(def = it) }
                    N("FÍS", p.phy, Modifier.weight(1f)) { p = p.copy(phy = it) }
                }
                T("PlayStyles / Funções", p.playStyles, Modifier.fillMaxWidth()) { p = p.copy(playStyles = it) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    T("Valor (€)", p.value.toString(), Modifier.weight(1f), KeyboardType.Number) { p = p.copy(value = it.toLongOrNull() ?: 0) }
                    T("Salário (€/sem)", p.wage.toString(), Modifier.weight(1f), KeyboardType.Number) { p = p.copy(wage = it.toLongOrNull() ?: 0) }
                    N("Contrato (anos)", p.contract, Modifier.weight(1f)) { p = p.copy(contract = it) }
                }
                Text("Desempenho na temporada", fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    N("Jogos", p.matches, Modifier.weight(1f)) { p = p.copy(matches = it) }
                    N("Gols", p.goals, Modifier.weight(1f)) { p = p.copy(goals = it) }
                    N("Assist.", p.assists, Modifier.weight(1f)) { p = p.copy(assists = it) }
                    T("Nota", p.avgRating.toString(), Modifier.weight(1f), KeyboardType.Decimal) { p = p.copy(avgRating = it.toDoubleOrNull() ?: 0.0) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(p.youth, { p = p.copy(youth = it) }); Text("Da base")
                    Spacer(Modifier.width(12.dp))
                    Checkbox(p.loaned, { p = p.copy(loaned = it) }); Text("Emprestado")
                }
                Text("Plano de desenvolvimento", fontWeight = FontWeight.Bold)
                Text(Logic.plan(p), fontSize = 13.sp)
                if (evo.isNotEmpty()) {
                    Text("Evolução", fontWeight = FontWeight.Bold)
                    evo.forEach { Text("Temp. ${it.season}: GER ${it.ovr} · POT ${it.pot} · RIT/FIN/PAS/DRI/DEF/FÍS ${it.attrs}", fontSize = 12.sp) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.save(p.copy(owned = true)); onClose() }, enabled = p.name.isNotBlank()) { Text("Salvar") }
                    OutlinedButton(onClick = onClose) { Text("Cancelar") }
                    if (init.id != 0L) TextButton(onClick = { vm.delete(init); onClose() }) { Text("Excluir", color = Color(0xFFEF5350)) }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

// ---------- SCOUT ----------
@Composable
fun ScoutScreen(vm: VM, c: Club, all: List<Player>) {
    var mode by remember { mutableIntStateOf(0) }
    var pos by remember { mutableStateOf("") }
    var maxAge by remember { mutableStateOf("") }
    var minOvr by remember { mutableStateOf("") }
    var maxVal by remember { mutableStateOf("") }
    var cmp by remember { mutableStateOf<Player?>(null) }
    val market = all.filter { !it.owned }
    val list = when (mode) {
        1 -> Logic.recommend(c, all).map { it.p }
        2 -> market.filter { it.shortlist }
        else -> market.filter {
            (pos.isBlank() || Logic.fits(it, pos.uppercase().trim())) &&
                (maxAge.toIntOrNull()?.let { a -> it.age <= a } ?: true) &&
                (minOvr.toIntOrNull()?.let { o -> it.ovr >= o } ?: true) &&
                (maxVal.toLongOrNull()?.let { v -> it.value <= v * 1_000_000 } ?: true)
        }.sortedByDescending { it.ovr }
    }
    val recs = if (mode == 1) Logic.recommend(c, all).associateBy { it.p.id } else emptyMap()
    val importMkt = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.importMarket(u) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Mercado", "Recomendados", "Shortlist").forEachIndexed { i, l -> FilterChip(mode == i, { mode = i }, { Text(l) }) }
            }
        }
        if (mode == 0) item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                T("Pos", pos, Modifier.weight(1f)) { pos = it }
                T("Idade ≤", maxAge, Modifier.weight(1f), KeyboardType.Number) { maxAge = it }
                T("GER ≥", minOvr, Modifier.weight(1f), KeyboardType.Number) { minOvr = it }
                T("Valor ≤ M€", maxVal, Modifier.weight(1.2f), KeyboardType.Number) { maxVal = it }
            }
        }
        item { Text("${list.size} jogadores · orçamento ${money(c.budget)}", fontSize = 12.sp) }
        items(list, key = { it.id }) { p ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name, fontWeight = FontWeight.Bold)
                            Text("${p.pos} · ${p.age} anos · ${money(p.value)} · ${money(p.wage)}/sem · ${p.contract}a", fontSize = 12.sp)
                        }
                        Text("${p.ovr}/${p.pot}", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                    recs[p.id]?.let { Text("Motivo: ${it.why}", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { vm.save(p.copy(shortlist = !p.shortlist)) }) {
                            Icon(Icons.Default.Star, "Shortlist", tint = if (p.shortlist) Color(0xFFFFCA28) else Color.Gray)
                        }
                        TextButton(onClick = { cmp = p }) { Text("Comparar") }
                        TextButton(onClick = { vm.hire(p) }, enabled = p.value <= c.budget) { Text("Contratar") }
                    }
                    if (p.shortlist) T("Anotação", p.note, Modifier.fillMaxWidth()) { vm.save(p.copy(note = it)) }
                }
            }
        }
        item { OutlinedButton(onClick = { importMkt.launch(arrayOf("*/*")) }) { Text("Importar base de jogadores (JSON)") } }
    }
    cmp?.let { m ->
        val mine = Logic.depth(all, m.pos).firstOrNull()
        AlertDialog(onDismissRequest = { cmp = null }, confirmButton = { TextButton({ cmp = null }) { Text("Fechar") } },
            title = { Text("Comparação") },
            text = {
                Column {
                    val rows = listOf<Pair<String, (Player) -> String>>("GER" to { it.ovr.toString() }, "POT" to { it.pot.toString() }, "Idade" to { it.age.toString() },
                        "RIT" to { it.pac.toString() }, "FIN" to { it.sho.toString() }, "PAS" to { it.pas.toString() }, "DRI" to { it.dri.toString() },
                        "DEF" to { it.def.toString() }, "FÍS" to { it.phy.toString() }, "Valor" to { money(it.value) }, "Salário" to { money(it.wage) })
                    Row { Text("", Modifier.weight(0.7f)); Text(mine?.name ?: "(sem titular)", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 12.sp); Text(m.name, Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                    rows.forEach { (l, f) ->
                        Row { Text(l, Modifier.weight(0.7f), fontSize = 12.sp); Text(mine?.let(f) ?: "-", Modifier.weight(1f), fontSize = 12.sp); Text(f(m), Modifier.weight(1f), fontSize = 12.sp) }
                    }
                }
            })
    }
}

// ---------- CAMPO ----------
@Composable
fun DepthScreen(c: Club, all: List<Player>) {
    val slots = Logic.slotsOf(c.formation)
    val order = listOf("ST", "CF", "LW", "RW", "CAM", "LM", "RM", "CM", "CDM", "LB", "CB", "RB", "GK")
    val own = all.filter { it.owned }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("Mapa do elenco · ${c.formation}", fontSize = 22.sp, fontWeight = FontWeight.Bold) }
        items(slots.distinct().sortedBy { order.indexOf(it) }) { pos ->
            val need = slots.count { it == pos }
            val d = Logic.depth(own, pos)
            val gap = d.size < need + 1
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = if (gap) Color(0xFF3A1F1F) else MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(12.dp)) {
                    Text("$pos (x$need)${if (gap) " · LACUNA" else ""}", fontWeight = FontWeight.Bold)
                    d.forEachIndexed { i, p -> Text("${if (i < need) "● Titular" else "○ Reserva"}: ${p.name} (${p.ovr})", fontSize = 13.sp) }
                    if (d.isEmpty()) Text("Ninguém na posição", fontSize = 13.sp)
                }
            }
        }
        val youth = own.filter { it.youth }
        if (youth.isNotEmpty()) {
            item { Text("Base", fontWeight = FontWeight.Bold) }
            items(youth) { Text("${it.name} · ${it.pos} · ${it.ovr}/${it.pot} · ${it.age}a", fontSize = 13.sp) }
        }
    }
}

// ---------- ALERTAS ----------
@Composable
fun AlertsScreen(c: Club, all: List<Player>) {
    val al = Logic.alerts(c, all)
    val own = all.filter { it.owned }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("Alertas (${al.size})", fontSize = 22.sp, fontWeight = FontWeight.Bold) }
        items(al) { Card(Modifier.fillMaxWidth()) { Text(it, Modifier.padding(12.dp), fontSize = 13.sp) } }
        item { Text("Temporada ${c.season}: ${c.wins}V ${c.draws}E ${c.losses}D", fontWeight = FontWeight.Bold) }
        item { Text("Artilharia", fontWeight = FontWeight.Bold) }
        items(own.sortedByDescending { it.goals }.take(5)) { Text("${it.name}: ${it.goals} gols", fontSize = 13.sp) }
        item { Text("Assistências", fontWeight = FontWeight.Bold) }
        items(own.sortedByDescending { it.assists }.take(5)) { Text("${it.name}: ${it.assists}", fontSize = 13.sp) }
        item { Text("Melhores notas", fontWeight = FontWeight.Bold) }
        items(own.filter { it.matches > 0 }.sortedByDescending { it.avgRating }.take(5)) { Text("${it.name}: ${it.avgRating}", fontSize = 13.sp) }
    }
}

// ---------- CLUBE ----------
@Composable
fun ClubScreen(vm: VM, c: Club) {
    var d by remember(c) { mutableStateOf(c) }
    val exp = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u -> if (u != null) vm.export(u) }
    val imp = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.import(u) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Clube", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        T("Nome", d.name, Modifier.fillMaxWidth()) { d = d.copy(name = it) }
        T("Cor (#RRGGBB)", d.color, Modifier.fillMaxWidth()) { d = d.copy(color = it) }
        T("Orçamento de transferências (€)", d.budget.toString(), Modifier.fillMaxWidth(), KeyboardType.Number) { d = d.copy(budget = it.toLongOrNull() ?: 0) }
        T("Folha salarial (€/sem)", d.wageBudget.toString(), Modifier.fillMaxWidth(), KeyboardType.Number) { d = d.copy(wageBudget = it.toLongOrNull() ?: 0) }
        Text("Filosofia")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("JOVENS", "BALANCEADO", "VETERANOS").forEach { f -> FilterChip(d.philosophy == f, { d = d.copy(philosophy = f) }, { Text(f, fontSize = 11.sp) }) }
        }
        Text("Formação")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Logic.formations.keys.forEach { f -> FilterChip(d.formation == f, { d = d.copy(formation = f) }, { Text(f, fontSize = 11.sp) }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            N("V", d.wins, Modifier.weight(1f)) { d = d.copy(wins = it) }
            N("E", d.draws, Modifier.weight(1f)) { d = d.copy(draws = it) }
            N("D", d.losses, Modifier.weight(1f)) { d = d.copy(losses = it) }
        }
        Button(onClick = { vm.saveClub(d) }, Modifier.fillMaxWidth()) { Text("Salvar clube") }
        HorizontalDivider()
        Button(onClick = { vm.newSeason() }, Modifier.fillMaxWidth()) { Text("Encerrar temporada ${c.season} e iniciar a próxima") }
        OutlinedButton(onClick = { exp.launch("fc27_backup.json") }, Modifier.fillMaxWidth()) { Text("Exportar backup (JSON)") }
        OutlinedButton(onClick = { imp.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth()) { Text("Importar backup (JSON)") }
    }
}app/src/main/java/com/fc27/coach/UI.kt
