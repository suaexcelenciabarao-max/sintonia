package androidx.activity.compose
import androidx.compose.runtime.Composable
@Composable fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) = tv.sintonia.janela.Back.Handle(enabled, onBack)
class Launcher { fun launch(x: String) {} }
/** No Windows não há permissão a pedir. */
@Composable fun rememberLauncherForActivityResult(c: androidx.activity.result.contract.ActivityResultContracts.RequestPermission, f: (Boolean) -> Unit) = Launcher()
