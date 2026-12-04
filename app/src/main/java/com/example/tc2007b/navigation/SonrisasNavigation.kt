package com.example.tc2007b.navigation

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.tc2007b.BuildConfig
import com.example.tc2007b.components.BottomMenu
import com.example.tc2007b.data.Account
import com.example.tc2007b.data.ApiError
import com.example.tc2007b.data.ApiSession
import com.example.tc2007b.data.AppData
import com.example.tc2007b.data.AppSnapshot
import com.example.tc2007b.data.Coverage
import com.example.tc2007b.data.DayRecord
import com.example.tc2007b.data.Incident
import com.example.tc2007b.data.MonthReport
import com.example.tc2007b.data.SessionStore
import com.example.tc2007b.data.serviceZone
import com.example.tc2007b.model.AttendanceRecord
import com.example.tc2007b.model.User
import com.example.tc2007b.model.Worker
import com.example.tc2007b.model.getDemoRecords
import com.example.tc2007b.model.getDemoWorkers
import com.example.tc2007b.model.role
import com.example.tc2007b.screens.AccountsScreen
import com.example.tc2007b.screens.AddAccount
import com.example.tc2007b.screens.AddResidence
import com.example.tc2007b.screens.AddWorkerMockup
import com.example.tc2007b.screens.AttendanceMockup
import com.example.tc2007b.screens.ConfirmationMockup
import com.example.tc2007b.screens.CoordinatorMockup
import com.example.tc2007b.screens.DirectionMockup
import com.example.tc2007b.screens.IncidentsScreen
import com.example.tc2007b.screens.LoginMockup
import com.example.tc2007b.screens.PendingScreen
import com.example.tc2007b.screens.ReportMockup
import com.example.tc2007b.screens.ResidencesMockup
import com.example.tc2007b.screens.StaffMockup
import com.example.tc2007b.screens.WorkerDetail
import com.example.tc2007b.ui.theme.Background
import com.example.tc2007b.ui.theme.Ink
import com.example.tc2007b.ui.theme.PaleBlue
import com.example.tc2007b.ui.theme.clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.LocalDate

// Regresa al inicio de sesión si el usuario no tiene acceso
@Composable
fun noAccess(onVolver: () -> Unit) {
    LaunchedEffect(Unit) { onVolver() }
}

private fun message(error: Exception): String = when (error) {
    is ApiError -> error.message.orEmpty()
    is IOException -> "No se pudo conectar con el servidor."
    else -> "No se pudo completar la operación."
}

@Composable
fun SonrisasApp() {
    val context = LocalContext.current.applicationContext
    val store = remember { SessionStore(context) }
    val data = remember { AppData(context) }
    val scope = rememberCoroutineScope()
    var credentials by remember { mutableStateOf<ApiSession?>(null) }
    var demoUser by remember { mutableStateOf<User?>(null) }
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    var online by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var snapshot by remember { mutableStateOf(AppSnapshot()) }
    var loginError by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var accountError by remember { mutableStateOf("") }
    var accounts by remember { mutableStateOf<List<Account>>(emptyList()) }
    var selectedResidence by rememberSaveable { mutableStateOf("") }
    var lastRecord by remember { mutableStateOf<AttendanceRecord?>(null) }
    val demoWorkers = remember { mutableStateListOf<Worker>().apply { addAll(getDemoWorkers()) } }
    val demoRecords = remember { mutableStateListOf<AttendanceRecord>().apply { addAll(getDemoRecords()) } }

    LaunchedEffect(Unit) {
        try {
            val saved = store.read()
            if (saved != null) {
                snapshot = data.snapshot(saved)
                credentials = saved
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            loginError = "No se pudo recuperar la sesión. Inicia sesión de nuevo."
        } finally {
            ready = true
        }
    }
    if (!ready) {
        Text("Cargando…", Modifier.padding(20.dp), color = Ink)
        return
    }

    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val session = credentials
    val profile = session?.profile ?: demoUser?.role
    val direction = profile == role.direccion
    val demo = session == null
    val name = session?.name?.substringBefore(' ')?.ifBlank { null } ?: session?.email?.substringBefore('@') ?: demoUser?.name.orEmpty()
    val workers = if (demo) demoWorkers else snapshot.workers
    val records = if (demo) demoRecords else snapshot.records
    val offices = if (demo) workers.map { it.residence }.distinct() else snapshot.residences.map { it.name }
    val ownResidence = if (session == null) demoUser?.residence.orEmpty()
    else snapshot.residences.firstOrNull { it.id == session.residenceId }?.name ?: "Estancia ${session.residenceId}"

    fun goHome() {
        val destination = if (credentials?.profile == role.direccion || demoUser?.role == role.direccion)
            ScreenNames.Direction.route else ScreenNames.Coordinator.route
        nav.navigate(destination) {
            popUpTo(nav.graph.id) { inclusive = true }
            launchSingleTop = true
        }
    }

    fun toLogin() {
        nav.navigate(ScreenNames.Login.route) {
            popUpTo(nav.graph.id) { inclusive = true }
            launchSingleTop = true
        }
    }

    suspend fun closeSession(active: ApiSession, explanation: String) {
        if (credentials != active) return
        credentials = null
        snapshot = AppSnapshot()
        lastRecord = null
        selectedResidence = ""
        refreshing = false
        notice = ""
        accountError = ""
        loginError = explanation
        toLogin()
        try {
            withContext(NonCancellable) {
                store.clear()
                data.logout(active)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            loginError = "Cierra la aplicación y vuelve a iniciar sesión."
        }
    }

    suspend fun refresh(active: ApiSession) {
        if (credentials != active || refreshing || !data.connected()) return
        refreshing = true
        try {
            data.reconcile(active)
            if (credentials == active) notice = ""
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (credentials == active) {
                if (error is ApiError && error.status == 401) {
                    closeSession(active, message(error))
                } else {
                    notice = message(error)
                }
            }
        } finally {
            if (credentials == active) {
                try {
                    snapshot = data.snapshot(active)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    notice = message(error)
                } finally {
                    refreshing = false
                }
            }
        }
    }

    fun logout(force: Boolean = false) {
        if (busy) return
        val active = credentials
        // Si hay registros sin enviar se avisa antes de cerrar sesión; no se borran (RF-08)
        if (active != null && !force && snapshot.queued.isNotEmpty()) {
            confirmLogout = true
            return
        }
        confirmLogout = false
        if (active == null) {
            demoUser = null
            lastRecord = null
            selectedResidence = ""
            toLogin()
        } else {
            busy = true
            scope.launch {
                try { closeSession(active, "") } finally { busy = false }
            }
        }
    }

    // Acciones que necesitan internet (bajas, eliminar, estancias). Al terminar se recargan los datos
    fun act(active: ApiSession, onError: (String) -> Unit = { notice = it }, action: suspend () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val done = action()
                Toast.makeText(context, done, Toast.LENGTH_SHORT).show()
                refresh(active)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (error is ApiError && error.status == 401) closeSession(active, message(error))
                else onError(message(error))
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(session) {
        val active = session ?: return@LaunchedEffect
        data.connectionChanges().collect { connected ->
            online = connected
            if (connected) refresh(active)
        }
    }
    // RF-08: mientras haya registros por enviar y conexión, se reintenta solo cada 30 segundos
    // (el primer intento al volver la red puede fallar si el servidor todavía no responde)
    LaunchedEffect(session) {
        val active = session ?: return@LaunchedEffect
        while (true) {
            delay(30_000)
            if (online && snapshot.queued.isNotEmpty()) refresh(active)
        }
    }
    LaunchedEffect(session) {
        val active = session ?: return@LaunchedEffect
        delay((active.expires * 1000 - System.currentTimeMillis()).coerceAtLeast(0))
        closeSession(active, "La sesión venció. Conéctate para iniciar sesión.")
    }

    val menuPage = when (route) {
        ScreenNames.Coordinator.route -> "home"
        ScreenNames.Staff.route -> "staff"
        ScreenNames.Attendance.route -> "attendance"
        ScreenNames.AttendanceConfirmation.route -> "confirmed"
        ScreenNames.Direction.route -> "summary"
        ScreenNames.Residences.route -> "residences"
        ScreenNames.Reports.route -> "reports"
        else -> ""
    }
    val accountRoute = "add_account"
    val accountsRoute = "accounts"
    val residenceRoute = "add_residence"
    val pendingRoute = "pending_sync"
    val incidentsRoute = "incidents"

    val currentDay = LocalDate.now(serviceZone)
    var coverageDateText by rememberSaveable { mutableStateOf(currentDay.toString()) }
    val coverageDay = if (direction) LocalDate.parse(coverageDateText) else currentDay
    var coverageReload by remember { mutableStateOf(0) }
    var coverage by remember(session, coverageDay) { mutableStateOf<List<Coverage>?>(null) }
    LaunchedEffect(session, route, online, coverageDay, snapshot, coverageReload) {
        if (session == null || !online ||
            route !in listOf(ScreenNames.Coordinator.route, ScreenNames.Direction.route)) return@LaunchedEffect
        try {
            coverage = data.coverage(session, coverageDay)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (error is ApiError && error.status == 401) closeSession(session, message(error))
            else {
                coverage = null
                if (!direction) notice = "No se pudo consultar la cobertura."
            }
        }
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("Hay registros sin enviar") },
            text = {
                Text(
                    "${snapshot.queued.size} registro(s) siguen guardados en este teléfono porque no se han podido enviar. " +
                            "Si cierras sesión no se pierden: se enviarán cuando vuelvas a entrar con internet."
                )
            },
            confirmButton = { TextButton(onClick = { logout(force = true) }) { Text("Cerrar sesión") } },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Seguir aquí") } },
        )
    }

    Scaffold(
        containerColor = Background,
        topBar = {
            // Deja espacio para la barra de estado del teléfono antes del aviso de conexión
            Column(Modifier.fillMaxWidth().background(PaleBlue).statusBarsPadding()) {
                if (session != null && route != ScreenNames.Login.route) {
                    val pending = snapshot.queued.size
                    Column(Modifier.fillMaxWidth().background(PaleBlue).padding(horizontal = 12.dp)) {
                        if (notice.isNotBlank() || !online || refreshing || pending > 0 || !snapshot.hasData) {
                            val status = when {
                                !online -> "Sin conexión · datos del dispositivo"
                                refreshing -> "Actualizando datos…"
                                notice.isNotBlank() -> notice
                                pending > 0 -> "$pending registro(s) por enviar"
                                else -> "Carga los datos de tu estancia."
                            }
                            Text(status, Modifier.padding(top = 6.dp), fontSize = 11.sp, color = Ink)
                            if (pending > 0 && route != pendingRoute) {
                                TextButton(onClick = { nav.navigate(pendingRoute) }) { Text("Ver pendientes ($pending)") }
                            } else if (online && !refreshing && (notice.isNotBlank() || !snapshot.hasData)) {
                                TextButton(onClick = { scope.launch { refresh(session) } }) { Text("Actualizar") }
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            if (profile != null && menuPage.isNotEmpty()) {
                BottomMenu(menuPage, direction) { page ->
                    val destination = when (page) {
                        "home" -> ScreenNames.Coordinator.route
                        "staff" -> ScreenNames.Staff.route
                        "attendance" -> ScreenNames.Attendance.route
                        "summary" -> ScreenNames.Direction.route
                        "residences" -> ScreenNames.Residences.route
                        else -> ScreenNames.Reports.route
                    }
                    nav.navigate(destination) {
                        val start = if (direction) ScreenNames.Direction.route else ScreenNames.Coordinator.route
                        popUpTo(start) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            }
        },
    ) { padding ->
        NavHost(nav, ScreenNames.Login.route, Modifier.fillMaxSize().padding(padding)) {
            composable(ScreenNames.Login.route) {
                if (credentials != null) {
                    LaunchedEffect(credentials) { goHome() }
                } else {
                    LoginMockup(busy, loginError,
                        onSubmit = { email, password ->
                            if (!busy) {
                                busy = true
                                loginError = ""
                                scope.launch {
                                    try {
                                        val server = BuildConfig.API_BASE_URL.ifBlank { store.lastServer() }
                                        val active = data.login(server, email, password)
                                        store.save(active)
                                        snapshot = data.snapshot(active)
                                        online = data.connected()
                                        selectedResidence = ""
                                        credentials = active
                                        goHome()
                                    } catch (error: CancellationException) {
                                        throw error
                                    } catch (error: Exception) {
                                        loginError = message(error)
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        },
                        onDemo = { user ->
                            demoUser = user
                            selectedResidence = ""
                            goHome()
                        },
                    )
                }
            }
            composable(ScreenNames.Coordinator.route) {
                if (profile != role.coordinacion) noAccess(::toLogin)
                else CoordinatorMockup(name, ownResidence, workers, records,
                    onAttendance = { nav.navigate(ScreenNames.Attendance.route) },
                    onStaff = { nav.navigate(ScreenNames.Staff.route) }, onLogout = ::logout, demo = demo,
                    coverage = coverage,
                    onIncidents = if (session == null) null else { { nav.navigate(incidentsRoute) } },
                )
            }
            composable(incidentsRoute) {
                if (session == null || profile != role.coordinacion) noAccess(::toLogin)
                else {
                    var items by remember(session) { mutableStateOf<List<Incident>?>(null) }
                    var feedback by remember { mutableStateOf("") }
                    var reload by remember { mutableStateOf(0) }
                    LaunchedEffect(session, online, reload) {
                        if (!online) return@LaunchedEffect
                        try {
                            items = data.incidents(session)
                            feedback = ""
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            if (error is ApiError && error.status == 401) closeSession(session, message(error))
                            else feedback = message(error)
                        }
                    }
                    IncidentsScreen(ownResidence, workers, snapshot.shifts, snapshot.rooms, items, busy, online, feedback,
                        onBack = { nav.popBackStack() }, onRetry = { reload++ },
                    ) { worker, type, day, reason, shift, room ->
                        act(session, onError = { feedback = it }) {
                            data.saveIncident(session, worker, type, day, reason, shift, room)
                            reload++
                            "Registro guardado."
                        }
                    }
                }
            }
            composable(ScreenNames.Staff.route) {
                if (profile != role.coordinacion) noAccess(::toLogin)
                else StaffMockup(ownResidence, workers, onAdd = { nav.navigate(ScreenNames.StaffAdd.route) },
                    onPerson = { nav.navigate(ScreenNames.StaffHandle.createRoute(it.id)) }, demo = demo)
            }
            composable(ScreenNames.StaffAdd.route) {
                if (profile != role.coordinacion) noAccess(::toLogin)
                else AddWorkerMockup(ownResidence, onBack = { nav.popBackStack() }, demo = demo, busy = busy) {
                        workerName, position ->
                    if (session == null) {
                        val id = (demoWorkers.maxOfOrNull { it.id } ?: 0) + 1
                        demoWorkers.add(Worker(id, workerName, position, ownResidence))
                        nav.popBackStack()
                    } else if (!busy) {
                        busy = true
                        scope.launch {
                            try {
                                data.queueStaff(session, workerName, position)
                                snapshot = data.snapshot(session)
                                nav.popBackStack()
                                refresh(session)
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                notice = message(error)
                            } finally {
                                busy = false
                            }
                        }
                    }
                }
            }
            composable(ScreenNames.StaffHandle.route, listOf(navArgument("id") { type = NavType.IntType })) { entry ->
                if (profile != role.coordinacion) noAccess(::toLogin)
                else {
                    val id = entry.arguments?.getInt("id")
                    WorkerDetail(workers.firstOrNull { it.id == id && it.residence == ownResidence },
                        onBack = { nav.popBackStack() }, demo = demo, busy = busy, online = online,
                        onDismiss = if (session == null || id == null) null else { date ->
                            act(session) {
                                data.dismissWorker(session, id, date)
                                "Baja registrada con fecha $date."
                            }
                        },
                        onDelete = if (session == null || id == null) null else {
                            {
                                act(session) {
                                    data.deleteWorker(session, id)
                                    nav.popBackStack()
                                    "Persona eliminada."
                                }
                            }
                        })
                }
            }
            composable(ScreenNames.Attendance.route) {
                if (profile != role.coordinacion) noAccess(::toLogin)
                else AttendanceMockup(ownResidence, workers, onBack = { nav.popBackStack() }, demo = demo,
                    busy = busy, shifts = snapshot.shifts, rooms = snapshot.rooms,
                    onAllEntries = if (session == null) null else { shift, room ->
                        if (!busy) {
                            busy = true
                            scope.launch {
                                try {
                                    // Quien ya tiene horario hoy usa su turno y su sala; los demás, los elegidos
                                    val items = workers.filter {
                                        it.residence == ownResidence && it.active && it.id > 0 && it.entry == null && !it.absent
                                    }.map { worker ->
                                        Triple(
                                            worker,
                                            snapshot.shifts.firstOrNull { it.id == worker.shiftId } ?: shift,
                                            if (snapshot.rooms.any { it.id == worker.roomId }) worker.roomId else room,
                                        )
                                    }
                                    val saved = data.queueEntryForAll(session, items)
                                    snapshot = data.snapshot(session)
                                    Toast.makeText(context, "Entrada registrada para $saved persona(s).", Toast.LENGTH_SHORT).show()
                                    refresh(session)
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (error: Exception) {
                                    notice = message(error)
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    },
                    openDepartures = snapshot.openDepartures,
                    onAllExits = if (session == null) null else { departures ->
                        if (!busy) {
                            busy = true
                            scope.launch {
                                try {
                                    val saved = data.queueExitForAll(session, departures)
                                    snapshot = data.snapshot(session)
                                    val text = if (saved > 0) "Se guardaron $saved salida(s)."
                                        else "Todavía no hay salidas nuevas para guardar."
                                    Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                                    refresh(session)
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (error: Exception) {
                                    notice = message(error)
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    }) { worker, isEntry, shift, room ->
                    if (session == null) {
                        val index = demoWorkers.indexOfFirst { it.id == worker.id }
                        if (index >= 0) {
                            val time = clock
                            demoWorkers[index] = if (isEntry) worker.copy(entry = time, exit = null) else worker.copy(exit = time)
                            val record = AttendanceRecord(worker.id, worker.name, worker.type, time, isEntry, worker.residence)
                            demoRecords.add(0, record)
                            lastRecord = record
                            nav.navigate(ScreenNames.AttendanceConfirmation.route)
                        }
                    } else if (!busy && shift != null && room > 0) {
                        busy = true
                        scope.launch {
                            try {
                                lastRecord = data.queueAttendance(session, worker, isEntry, shift, room)
                                snapshot = data.snapshot(session)
                                nav.navigate(ScreenNames.AttendanceConfirmation.route)
                                refresh(session)
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                notice = message(error)
                            } finally {
                                busy = false
                            }
                        }
                    }
                }
            }
            composable(ScreenNames.AttendanceConfirmation.route) {
                if (profile != role.coordinacion) noAccess(::toLogin)
                else {
                    val last = lastRecord
                    if (last == null) {
                        LaunchedEffect(Unit) { goHome() }
                    } else {
                        val queued = !demo && snapshot.queued.any {
                            it.kind == (if (last.isEntry) "entrada" else "salida") &&
                                    org.json.JSONObject(it.contents).optInt("id_personal") == last.workerId
                        }
                        ConfirmationMockup(last, workers, onAgain = { nav.popBackStack() }, onHome = ::goHome,
                            demo = demo, queued = queued)
                    }
                }
            }
            composable(ScreenNames.Direction.route) {
                if (!direction) noAccess(::toLogin)
                else DirectionMockup(name, workers, onResidence = {
                    selectedResidence = it
                    nav.navigate(ScreenNames.Reports.route)
                }, onLogout = ::logout, residences = offices, onAddAccount = if (session == null) null else {
                    { accountError = ""; nav.navigate(accountRoute) }
                }, demo = demo, onAccounts = if (session == null) null else {
                    { accountError = ""; nav.navigate(accountsRoute) }
                }, coverage = coverage, coverageDate = if (session == null) null else coverageDay,
                    onCoverageDate = {
                        coverageDateText = it.toString()
                        coverageReload++
                    },
                )
            }
            composable(ScreenNames.Residences.route) {
                if (!direction) noAccess(::toLogin)
                else ResidencesMockup(workers, offices, demo,
                    onAdd = if (session == null) null else {
                        { accountError = ""; nav.navigate(residenceRoute) }
                    },
                    onDelete = if (session == null) null else { name ->
                        val office = snapshot.residences.firstOrNull { it.name == name }
                        if (office != null) act(session) {
                            data.deleteResidence(session, office.id)
                            "Estancia eliminada."
                        }
                    },
                    busy = busy,
                ) {
                    selectedResidence = it
                    nav.navigate(ScreenNames.Reports.route)
                }
            }
            composable(ScreenNames.Reports.route) {
                if (session == null || !direction) noAccess(::toLogin)
                else {
                    val office = snapshot.residences.firstOrNull { it.name == selectedResidence }
                        ?: snapshot.residences.firstOrNull()
                    var dateText by rememberSaveable { mutableStateOf(currentDay.toString()) }
                    var monthly by rememberSaveable { mutableStateOf(false) }
                    var reload by remember { mutableStateOf(0) }
                    val date = LocalDate.parse(dateText)
                    var daily by remember(session, office, date) { mutableStateOf<List<DayRecord>?>(null) }
                    var month by remember(session, office, date) { mutableStateOf<MonthReport?>(null) }
                    var incidents by remember(session, office, date) { mutableStateOf<List<Incident>?>(null) }
                    var feedback by remember(session, office, date, monthly) { mutableStateOf("") }
                    LaunchedEffect(session, office, date, monthly, online, reload) {
                        if (!online || office == null) return@LaunchedEffect
                        feedback = "Consultando reporte…"
                        try {
                            if (monthly) {
                                month = data.monthlyReport(session, office.id, date)
                                incidents = data.incidents(session, office.id)
                            }
                            else daily = data.dailyReport(session, office.id, date)
                            feedback = ""
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            if (error is ApiError && error.status == 401) closeSession(session, message(error))
                            else feedback = message(error)
                        }
                    }
                    ReportMockup(office?.name.orEmpty(), offices, date, monthly, daily, month, incidents,
                        if (online) feedback else "Conéctate para actualizar el reporte.",
                        onResidence = { selectedResidence = it },
                        onDate = { dateText = it.toString(); reload++ },
                        onMode = { monthly = !monthly },
                    )
                }
            }
            composable(accountRoute) {
                if (session == null || !direction) noAccess(::toLogin)
                else AddAccount(snapshot.residences, busy, online, accountError, onBack = { nav.popBackStack() }) {
                        accountName, email, password, accountProfile, office ->
                    if (!busy) {
                        busy = true
                        accountError = ""
                        scope.launch {
                            try {
                                data.newAccount(session, accountName, email, password, accountProfile, office)
                                Toast.makeText(context, "Cuenta registrada.", Toast.LENGTH_SHORT).show()
                                nav.popBackStack()
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                if (error is ApiError && error.status == 401) closeSession(session, message(error))
                                else accountError = message(error)
                            } finally {
                                busy = false
                            }
                        }
                    }
                }
            }
            composable(residenceRoute) {
                if (session == null || !direction) noAccess(::toLogin)
                else AddResidence(busy, online, accountError, onBack = { nav.popBackStack() }) { officeName, location, room, minimum ->
                    accountError = ""
                    act(session, onError = { accountError = it }) {
                        data.newResidence(session, officeName, location, room, minimum)
                        nav.popBackStack()
                        "Estancia registrada."
                    }
                }
            }
            composable(accountsRoute) {
                if (session == null || !direction) noAccess(::toLogin)
                else {
                    LaunchedEffect(session) {
                        try {
                            accounts = data.accounts(session)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            accountError = message(error)
                        }
                    }
                    AccountsScreen(accounts, snapshot.residences, session.id, busy, online, accountError,
                        onBack = { nav.popBackStack() }) { account ->
                        accountError = ""
                        act(session, onError = { accountError = it }) {
                            val deleted = data.deleteAccount(session, account.id)
                            accounts = data.accounts(session)
                            if (deleted) "Cuenta eliminada." else "Se quitó el acceso. Su historial se conserva."
                        }
                    }
                }
            }
            composable(pendingRoute) {
                if (session == null || profile != role.coordinacion) noAccess(::toLogin)
                else PendingScreen(snapshot.queued, refreshing || busy, names = snapshot.workers.associate { it.id to it.name }, onBack = { nav.popBackStack() },
                    onRetry = {
                        scope.launch {
                            data.retry(session)
                            snapshot = data.snapshot(session)
                            refresh(session)
                        }
                    },
                    onDiscard = { id ->
                        scope.launch {
                            val item = snapshot.queued.firstOrNull { it.id == id }
                            data.discard(session, id)
                            if (item != null && item.kind != "personal") lastRecord = null
                            snapshot = data.snapshot(session)
                        }
                    },
                )
            }
        }
    }
}