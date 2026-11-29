package com.example.tc2007b.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.tc2007b.components.BottomMenu
import com.example.tc2007b.data.ApiClient
import com.example.tc2007b.data.ApiException
import com.example.tc2007b.data.Option
import com.example.tc2007b.data.PendingQueue
import com.example.tc2007b.data.Repository
import com.example.tc2007b.model.AttendanceRecord
import com.example.tc2007b.model.User
import com.example.tc2007b.model.Worker
import com.example.tc2007b.model.role
import com.example.tc2007b.screens.AddWorkerMockup
import com.example.tc2007b.screens.AttendanceMockup
import com.example.tc2007b.screens.ConfirmationMockup
import com.example.tc2007b.screens.CoordinatorMockup
import com.example.tc2007b.screens.DirectionMockup
import com.example.tc2007b.screens.LoginMockup
import com.example.tc2007b.screens.ReportMockup
import com.example.tc2007b.screens.ResidencesMockup
import com.example.tc2007b.screens.StaffMockup
import com.example.tc2007b.screens.WorkerDetail
import com.example.tc2007b.ui.theme.Background
import kotlinx.coroutines.launch

// Regresa al inicio de sesión si el usuario no tiene acceso
@Composable
fun noAccess(onVolver: () -> Unit) {
    LaunchedEffect(Unit) { onVolver() }
}

// Mensaje para mostrar cuando falla una llamada a la API
fun mensajeDeError(e: Throwable): String =
    when {
        ApiClient.esSinConexion(e) -> "No se pudo conectar con el servidor. Revisa tu conexión."
        e is ApiException -> e.message ?: "Error del servidor"
        else -> "Ocurrió un error inesperado."
    }

// Registros de hoy (entradas y salidas) para "Registros recientes", del más nuevo al más viejo
fun recordsFrom(workers: List<Worker>): List<AttendanceRecord> =
    workers
        .flatMap { w ->
            listOfNotNull(
                w.entry?.let { AttendanceRecord(w.id, w.name, w.type, it, true, w.residence) },
                w.exit?.let { AttendanceRecord(w.id, w.name, w.type, it, false, w.residence) },
            )
        }
        .sortedByDescending { it.time }

@Composable
fun SonrisasApp() {
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    remember { PendingQueue.init(context.applicationContext) }
    var confirmLogout by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val workers = remember { mutableStateListOf<Worker>() }
    val shifts = remember { mutableStateListOf<Option>() }
    val rooms = remember { mutableStateListOf<Option>() }
    var user by remember { mutableStateOf<User?>(null) }
    var loading by remember { mutableStateOf(false) }
    var loginError by remember { mutableStateOf<String?>(null) }
    var selectedResidence by rememberSaveable { mutableStateOf("") }
    var lastRecord by remember { mutableStateOf<AttendanceRecord?>(null) }
    val current = user
    val isDirection = current?.role == role.direccion
    val ownResidence = current?.residence ?: ""
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route

    // Manda al inicio de sesión y borra el historial de navegación
    val toLogin = {
        nav.navigate(ScreenNames.Login.route) { popUpTo(nav.graph.id) { inclusive = true } }
    }
    // Al cerrar sesión se borran el token y los datos de la estancia (dispositivo compartido)
    val doLogOut = {
        confirmLogout = false
        Repository.logout()
        user = null
        workers.clear()
        shifts.clear()
        rooms.clear()
        toLogin()
    }
    // Si hay registros sin enviar se avisa antes de cerrar sesión (no se borran: se envían cuando
    // una coordinadora de la misma estancia vuelva a entrar con internet)
    val logOut = {
        val u = user
        if (u != null && PendingQueue.forResidence(u.residence_id).isNotEmpty()) confirmLogout = true
        else doLogOut()
    }

    // Vuelve a pedir a la API los datos que ve el usuario
    suspend fun refresh() {
        val u = user ?: return
        if (u.role == role.coordinacion) {
            val data =
                try {
                    // Primero se envían los pendientes (RF-08) y luego se pide la lista actualizada
                    val rechazados = Repository.sync(u.residence_id)
                    if (rechazados.isNotEmpty())
                        scope.launch {
                            snackbar.showSnackbar("No se pudo enviar: " + rechazados.joinToString("; "))
                        }
                    Repository.residence(u.residence_id, u.residence)
                } catch (e: Exception) {
                    // Sin internet se sigue trabajando con la última lista y los pendientes encima
                    if (ApiClient.esSinConexion(e) && workers.isNotEmpty()) {
                        val local = Repository.withPending(workers.toList(), u.residence_id)
                        workers.clear()
                        workers.addAll(local)
                    }
                    throw e
                }
            workers.clear()
            workers.addAll(Repository.withPending(data.workers, u.residence_id))
            shifts.clear()
            shifts.addAll(data.shifts)
            rooms.clear()
            rooms.addAll(data.rooms)
        } else {
            val all = Repository.allResidences()
            workers.clear()
            workers.addAll(all)
            if (selectedResidence.isEmpty()) selectedResidence = all.firstOrNull()?.residence ?: ""
        }
    }

    // Ejecuta una acción contra la API; si el token venció regresa al login
    fun run(action: suspend () -> Unit) {
        scope.launch {
            loading = true
            try {
                action()
            } catch (e: Exception) {
                if (e is ApiException && e.code == 401 && user != null) {
                    logOut()
                    loginError = "Tu sesión terminó. Vuelve a iniciar sesión."
                } else {
                    snackbar.showSnackbar(mensajeDeError(e))
                }
            } finally {
                loading = false
            }
        }
    }

    // Al volver la conexión se envían solos los registros pendientes (RF-08)
    DisposableEffect(Unit) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val callback =
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    scope.launch {
                        val u = user
                        if (u != null && u.role == role.coordinacion &&
                            PendingQueue.forResidence(u.residence_id).isNotEmpty()
                        ) {
                            val antes = PendingQueue.forResidence(u.residence_id).size
                            run { refresh() }
                            snackbar.showSnackbar("Conexión recuperada: enviando $antes registro(s) pendiente(s).")
                        }
                    }
                }
            }
        cm.registerDefaultNetworkCallback(callback)
        onDispose { cm.unregisterNetworkCallback(callback) }
    }

    if (confirmLogout) {
        val n = user?.let { PendingQueue.forResidence(it.residence_id).size } ?: 0
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("Hay registros sin enviar") },
            text = {
                Text(
                    "$n registro(s) de asistencia siguen guardados en este teléfono porque no hay internet. " +
                        "Si cierras sesión no se pierden: se enviarán cuando alguien de esta estancia vuelva a entrar con conexión."
                )
            },
            confirmButton = { TextButton({ doLogOut() }) { Text("Cerrar sesión") } },
            dismissButton = { TextButton({ confirmLogout = false }) { Text("Seguir aquí") } },
        )
    }

    val barRoutes =
        listOf(
            ScreenNames.Coordinator.route,
            ScreenNames.Staff.route,
            ScreenNames.Attendance.route,
            ScreenNames.AttendanceConfirmation.route,
            ScreenNames.Direction.route,
            ScreenNames.Residences.route,
            ScreenNames.Reports.route,
        )
    val menuPage =
        when (route) {
            ScreenNames.Coordinator.route -> "home"
            ScreenNames.Staff.route -> "staff"
            ScreenNames.Attendance.route -> "attendance"
            ScreenNames.AttendanceConfirmation.route -> "confirmed"
            ScreenNames.Direction.route -> "summary"
            ScreenNames.Residences.route -> "residences"
            ScreenNames.Reports.route -> "reports"
            else -> ""
        }

    Scaffold(
        containerColor = Background,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (current != null && route in barRoutes) {
                BottomMenu(menuPage, isDirection) { page ->
                    val destination =
                        when (page) {
                            "home" -> ScreenNames.Coordinator.route
                            "staff" -> ScreenNames.Staff.route
                            "attendance" -> ScreenNames.Attendance.route
                            "summary" -> ScreenNames.Direction.route
                            "residences" -> ScreenNames.Residences.route
                            else -> ScreenNames.Reports.route
                        }
                    nav.navigate(destination) {
                        val start =
                            if (isDirection) ScreenNames.Direction.route
                            else ScreenNames.Coordinator.route
                        popUpTo(start) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = nav,
            startDestination = ScreenNames.Login.route,
            modifier = Modifier.fillMaxSize().padding(innerPadding),
        ) {
            composable(ScreenNames.Login.route) {
                LoginMockup(loading, loginError) { correo, password ->
                    scope.launch {
                        loading = true
                        loginError = null
                        try {
                            val logged = Repository.login(correo, password)
                            user = logged
                            refresh()
                            val destination =
                                if (logged.role == role.direccion) ScreenNames.Direction.route
                                else ScreenNames.Coordinator.route
                            nav.navigate(destination) {
                                popUpTo(ScreenNames.Login.route) { inclusive = true }
                            }
                        } catch (e: Exception) {
                            Repository.logout()
                            user = null
                            loginError = mensajeDeError(e)
                        } finally {
                            loading = false
                        }
                    }
                }
            }
            composable(ScreenNames.Coordinator.route) {
                if (current == null || current.role != role.coordinacion) {
                    noAccess(toLogin)
                } else {
                    LaunchedEffect(Unit) { run { refresh() } }
                    CoordinatorMockup(
                        current.name,
                        ownResidence,
                        workers,
                        recordsFrom(workers),
                        PendingQueue.items.count { it.estanciaId == current.residence_id },
                        onAttendance = { nav.navigate(ScreenNames.Attendance.route) },
                        onStaff = { nav.navigate(ScreenNames.Staff.route) },
                        onLogout = logOut,
                    )
                }
            }
            composable(ScreenNames.Staff.route) {
                if (current == null || current.role != role.coordinacion) {
                    noAccess(toLogin)
                } else {
                    StaffMockup(
                        ownResidence,
                        workers,
                        onAdd = { nav.navigate(ScreenNames.StaffAdd.route) },
                        onPerson = { person ->
                            nav.navigate(ScreenNames.StaffHandle.createRoute(person.id))
                        },
                    )
                }
            }
            composable(ScreenNames.StaffAdd.route) {
                if (current == null || current.role != role.coordinacion) {
                    noAccess(toLogin)
                } else {
                    AddWorkerMockup(ownResidence, loading, onBack = { nav.popBackStack() }) {
                        name,
                        type ->
                        run {
                            Repository.addWorker(current.residence_id, name, type)
                            refresh()
                            nav.popBackStack()
                            snackbar.showSnackbar("$name quedó registrada en el personal.")
                        }
                    }
                }
            }
            composable(
                route = ScreenNames.StaffHandle.route,
                arguments = listOf(navArgument("id") { type = NavType.IntType }),
            ) { backStackEntry ->
                if (current == null || current.role != role.coordinacion) {
                    noAccess(toLogin)
                } else {
                    val id = backStackEntry.arguments?.getInt("id")
                    val person = workers.firstOrNull { it.id == id && it.residence == ownResidence }
                    WorkerDetail(person, onBack = { nav.popBackStack() })
                }
            }
            composable(ScreenNames.Attendance.route) {
                if (current == null || current.role != role.coordinacion) {
                    noAccess(toLogin)
                } else {
                    AttendanceMockup(
                        ownResidence,
                        workers,
                        shifts,
                        rooms,
                        loading,
                        onBack = { nav.popBackStack() },
                    ) { worker, isEntry, shift, roomId ->
                        run {
                            val time = Repository.ahora()
                            val record =
                                if (isEntry) Repository.entryRecord(worker, shift!!, roomId!!, time)
                                else Repository.exitRecord(worker, time)
                            try {
                                Repository.send(record)
                                refresh()
                            } catch (e: Exception) {
                                if (!ApiClient.esSinConexion(e)) throw e
                                // Sin internet: se guarda en el teléfono y se envía al reconectar
                                PendingQueue.add(record)
                                val local = Repository.withPending(workers.toList(), current.residence_id)
                                workers.clear()
                                workers.addAll(local)
                                scope.launch {
                                    snackbar.showSnackbar(
                                        "Sin internet: el registro se guardó en el teléfono y se enviará solo."
                                    )
                                }
                            }
                            lastRecord =
                                AttendanceRecord(
                                    worker.id,
                                    worker.name,
                                    worker.type,
                                    time,
                                    isEntry,
                                    ownResidence,
                                )
                            nav.navigate(ScreenNames.AttendanceConfirmation.route)
                        }
                    }
                }
            }
            composable(ScreenNames.AttendanceConfirmation.route) {
                if (current == null || current.role != role.coordinacion) {
                    noAccess(toLogin)
                } else {
                    ConfirmationMockup(
                        lastRecord,
                        workers,
                        onAgain = { nav.popBackStack() },
                        onHome = { nav.navigate(ScreenNames.Coordinator.route) },
                    )
                }
            }
            composable(ScreenNames.Direction.route) {
                if (current == null || current.role != role.direccion) {
                    noAccess(toLogin)
                } else {
                    LaunchedEffect(Unit) { run { refresh() } }
                    DirectionMockup(
                        current.name,
                        workers,
                        onResidence = { residence ->
                            selectedResidence = residence
                            nav.navigate(ScreenNames.Reports.route)
                        },
                        onLogout = logOut,
                    )
                }
            }
            composable(ScreenNames.Residences.route) {
                if (current == null || current.role != role.direccion) {
                    noAccess(toLogin)
                } else {
                    ResidencesMockup(workers) { residence ->
                        selectedResidence = residence
                        nav.navigate(ScreenNames.Reports.route)
                    }
                }
            }
            composable(ScreenNames.Reports.route) {
                if (current == null || current.role != role.direccion) {
                    noAccess(toLogin)
                } else {
                    ReportMockup(workers, selectedResidence) { selectedResidence = it }
                }
            }
        }
    }
}
