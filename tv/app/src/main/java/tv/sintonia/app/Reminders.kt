package tv.sintonia.app

import android.app.*
import android.content.*
import android.net.Uri
import android.os.*
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import tv.sintonia.app.data.Reminder
import tv.sintonia.app.ui.*

object Reminders {
    const val KEY = "lembrete"
    const val LEAD = 5 * 60_000L
    /** depois disso o programa já passou e o aviso não interessa mais */
    const val STALE = 30 * 60_000L
    const val HOW = "Na TV: Configurações, Aplicativos, Acesso especial, Sobrepor a outros apps, Sintonia."
    private const val CHANNEL = "lembretes"

    /** o Sintonia está na tela: o cartão pode ter botões, porque não há outro aplicativo para pausar */
    @Volatile var front = false
    fun canCover(c: Context) = Settings.canDrawOverlays(c)
    /** Tem som tocando no aparelho: o aviso aparece calado, porque o toque dele abaixa ou para o que está passando. */
    fun quiet(c: Context) = c.getSystemService(android.media.AudioManager::class.java).isMusicActive
    /** O canal de avisos certo para agora. O calado respeita quem desligou o normal nas configurações do Android. Nulo: não avisar. */
    @androidx.annotation.RequiresApi(26) fun channel(c: Context, id: String, label: String, level: Int): String? { val nm = c.getSystemService(NotificationManager::class.java); nm.createNotificationChannel(NotificationChannel(id, label, level))
        if (nm.getNotificationChannel(id)?.importance == NotificationManager.IMPORTANCE_NONE) return null; if (!quiet(c)) return id
        nm.createNotificationChannel(NotificationChannel(id + "_calado", "$label (sem som, com algo tocando)", level).apply { setSound(null, null) }); return id + "_calado" }
    fun askCover(c: Context): Boolean = try { c.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${c.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (e: ActivityNotFoundException) { false } catch (e: SecurityException) { false }

    private fun flags(f: Int) = f or PendingIntent.FLAG_IMMUTABLE
    private fun alarm(c: Context, key: String) = PendingIntent.getBroadcast(c, 0, Intent(c, ReminderReceiver::class.java).setData(Uri.fromParts(KEY, key, null)), flags(PendingIntent.FLAG_UPDATE_CURRENT))
    fun at(r: Reminder) = if (r.auto) r.start else r.start - LEAD

    fun schedule(c: Context, r: Reminder) {
        val m = c.getSystemService(AlarmManager::class.java); val t = at(r).coerceAtLeast(System.currentTimeMillis() + 1_000)
        if (Build.VERSION.SDK_INT >= 31 && !m.canScheduleExactAlarms()) m.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, alarm(c, r.key))
        else m.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, alarm(c, r.key))
    }
    fun cancel(c: Context, key: String) { c.getSystemService(AlarmManager::class.java).cancel(alarm(c, key)); Cover.hide(c, key); c.getSystemService(NotificationManager::class.java).cancel(key, 1) }

    fun ring(c: Context, r: Reminder) {
        val nm = c.getSystemService(NotificationManager::class.java)
        val open = PendingIntent.getActivity(c, 0, main(c, r.key).setData(Uri.fromParts(KEY, r.key, null)), flags(PendingIntent.FLAG_UPDATE_CURRENT))
        val b = if (Build.VERSION.SDK_INT >= 26) channel(c, CHANNEL, "Lembretes", NotificationManager.IMPORTANCE_HIGH)?.let { Notification.Builder(c, it) } else @Suppress("DEPRECATION") Notification.Builder(c).setPriority(Notification.PRIORITY_HIGH)
        if (b != null) nm.notify(r.key, 1, b.setSmallIcon(R.drawable.ic_launcher).setContentTitle(r.title).setContentText(whenText(r)).setContentIntent(open).setAutoCancel(true).build())
        // Com a TV em repouso fica só a notificação: não ligamos a tela de ninguém.
        // No perfil infantil nada aparece por cima: fica a notificação.
        if (!(c.applicationContext as App).prefs.getBoolean(tv.sintonia.app.data.Mine.KIDS, false) && c.getSystemService(PowerManager::class.java).isInteractive) try {
            // Uma tela nossa em cima de outro aplicativo faz ele pausar. Só abre com o Sintonia na frente ou quando a pessoa pediu para trocar de canal sozinho.
            if (!front && !r.auto) { if (canCover(c)) Cover.show(c, r) }
            else if (front || canCover(c)) c.startActivity(Intent(c, AlertActivity::class.java).putExtra(KEY, r.key).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or /* sem isto o Sintonia acha que a pessoa saiu e encolhe o canal */ Intent.FLAG_ACTIVITY_NO_USER_ACTION))
        } catch (e: RuntimeException) { android.util.Log.w("Lembretes", "a TV não deixou abrir o aviso", e) }
    }
    /** O mesmo cartão dos lembretes, usado para um gol. */
    suspend fun goal(c: Context, r: Reminder) { (c.applicationContext as App).repo.dao.remind(r); ring(c, r) }
    fun isGoal(r: Reminder) = r.key.startsWith("gol")
    fun main(c: Context, key: String) = Intent(c, MainActivity::class.java).putExtra(KEY, key).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    fun whenText(r: Reminder) = if (isGoal(r)) (if (r.channel.isEmpty()) r.label else "Passando em ${r.channel}") else (if (r.start > System.currentTimeMillis() + 30_000) "Começa às ${hour(r.start)}" else "Começando agora") + if (r.channel.isEmpty()) "" else " em ${r.channel}"
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val done = goAsync(); val dao = (c.applicationContext as App).repo.dao; val key = i.data?.takeIf { it.scheme == Reminders.KEY }?.schemeSpecificPart
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val now = System.currentTimeMillis()
                if (key == null) dao.reminders().forEach { if (it.start < now - Reminders.STALE) dao.dropReminder(it.key) else Reminders.schedule(c, it) }
                else dao.reminder(key)?.let { if (it.start < now - Reminders.STALE) dao.dropReminder(key) else Reminders.ring(c, it) }
            } finally { done.finish() }
        }
    }
}

/** Cartão transparente que aparece por cima do que a pessoa estiver vendo. */
class AlertActivity : ComponentActivity() {
    private var key by mutableStateOf("")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); key = intent.getStringExtra(Reminders.KEY).orEmpty()
        val dao = (application as App).repo.dao
        setContent {
            var r by remember { mutableStateOf<Reminder?>(null) }
            LaunchedEffect(key) { r = dao.reminder(key); if (r == null) finish() }
            r?.let { Card(it, { go(it) }) { lifecycleOwnerScope { dao.dropReminder(it.key) }; Reminders.cancel(this, it.key); finish() } }
        }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); key = intent.getStringExtra(Reminders.KEY).orEmpty() }
    private fun lifecycleOwnerScope(b: suspend () -> Unit) { CoroutineScope(Dispatchers.IO).launch { b() } }
    private fun go(r: Reminder) { getSystemService(NotificationManager::class.java).cancel(r.key, 1); startActivity(Reminders.main(this, r.key)); finish() }
}

@Composable private fun Card(r: Reminder, open: () -> Unit, close: () -> Unit) {
    var left by remember(r.key) { mutableIntStateOf(if (r.auto) 10 else if (Reminders.isGoal(r)) 12 else 60) }
    LaunchedEffect(r.key) { while (left > 0) { delay(1_000); left-- }; if (r.auto) open() else close() }
    androidx.activity.compose.BackHandler(onBack = close)
    if (Reminders.isGoal(r)) { val word = r.title.substringBefore(": ")
        CompositionLocalProvider(LocalFocusMemory provides remember(r.key) { FocusMemory() }) { Box(Modifier.fillMaxSize().padding(16.dp), Alignment.TopEnd) { ScoreCard(word, r.title.substringAfter(": ").removeSuffix("!"), r.label, "", null, sportOf(word), C.accent to Color(0xFF6FA8FF), r.channel, open, close = close) } }
        return
    }
    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalFocusMemory provides remember(r.key) { FocusMemory() }) {
            Column(Modifier.align(Alignment.BottomEnd).padding(40.dp).width(400.dp).clip(Round).background(Color(0xF71C212B)).padding(22.dp), Arrangement.spacedBy(7.dp)) {
                T(r.label, 13.sp, C.accent, true)
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) { T(r.title, 21.sp, bold = true, lines = 2) }
                T(Reminders.whenText(r) + if (r.auto) ". Abrindo em $left s." else "", 14.sp, C.dim, lines = 2)
                Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(10.dp)) { Btn("Assistir", first = r.auto, id = "abrir", onClick = open); Btn(if (r.auto) "Cancelar" else "Agora não", first = !r.auto, id = "fechar", onClick = close) }
            }
        }
    }
}

/** O cartão sem botões, para aparecer por cima de outro aplicativo. */
@Composable internal fun Paper(r: Reminder) {
    if (Reminders.isGoal(r)) { val word = r.title.substringBefore(": "); ScoreCard(word, r.title.substringAfter(": ").removeSuffix("!"), r.label, "", null, sportOf(word), C.accent to Color(0xFF6FA8FF), r.channel, {}, hands = false) { }; return }
    Column(Modifier.width(360.dp).clip(Round).background(Color(0xF71C212B)).padding(20.dp), Arrangement.spacedBy(6.dp)) {
        T(r.label, 13.sp, C.accent, true); T(r.title, 20.sp, bold = true, lines = 2); T(Reminders.whenText(r), 14.sp, C.dim, lines = 2); T("Abra o Sintonia para assistir", 12.sp, C.dim) }
}
