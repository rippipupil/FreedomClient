package com.freedomclient.util;

import com.freedomclient.FreedomClient;
import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;

import java.nio.file.Path;
import java.util.Locale;

/**
 * Programas que el cliente arranca aparte (Syncthing de FreedomPlayer): que se cierren con el juego pase lo que pase.
 * Si uno se quedara abierto, el launcher oficial de Minecraft creería que el juego sigue en marcha y no dejaría
 * volver a jugar ("This game is already running").
 */
public final class ChildProcesses {
	private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");

	private ChildProcesses() {
	}

	/**
	 * En Windows mete el proceso en un "trabajo" del sistema que lo cierra cuando se cierra el juego, aunque el juego
	 * acabe de golpe (cuelgue, se fuerce a cerrar...): Windows cierra el trabajo al terminar el proceso que lo tiene
	 * abierto, y con él todo lo que haya dentro. Los procesos que abra después también entran en el trabajo.
	 */
	public static void closeWithGame(Process process) {
		if (!WINDOWS) return;
		try {
			Pointer job = Jobs.job();
			if (job == null) return;
			Pointer handle = Jobs.API.OpenProcess(Jobs.PROCESS_SET_QUOTA | Jobs.PROCESS_TERMINATE, false, (int) process.pid());
			if (handle == null) return;
			if (!Jobs.API.AssignProcessToJobObject(job, handle)) FreedomClient.LOGGER.debug("Could not tie process {} to the game", process.pid());
			Jobs.API.CloseHandle(handle);
		} catch (Throwable e) {
			FreedomClient.LOGGER.debug("Could not tie process {} to the game", process.pid(), e);
		}
	}

	/**
	 * Cierra el proceso y todos los que haya abierto él: primero se apuntan sus hijos, luego se cierra él (para que no
	 * abra otro mientras) y después los hijos, y se mira otra vez por si quedaba alguno.
	 */
	public static void killTree(Process process) {
		if (process == null) return;
		java.util.List<ProcessHandle> children = process.descendants().toList();
		process.destroyForcibly();
		children.forEach(ProcessHandle::destroyForcibly);
		process.descendants().forEach(ProcessHandle::destroyForcibly);
		FreedomClient.LOGGER.info("Closed {} (pid {}) and {} process(es) it had opened", process.info().command().orElse("a helper program"),
				process.pid(), children.size());
	}

	/** Cierra los procesos que siguen abiertos de ese programa (por ejemplo, de una vez anterior que no se cerró). */
	public static void killLeftovers(Path executable) {
		String target = executable.toAbsolutePath().normalize().toString();
		long self = ProcessHandle.current().pid();
		ProcessHandle.allProcesses()
				.filter(handle -> handle.pid() != self)
				.filter(handle -> handle.info().command().map(command -> samePath(command, target)).orElse(false))
				.forEach(handle -> {
					FreedomClient.LOGGER.info("Closing {} left open from before (pid {})", executable.getFileName(), handle.pid());
					handle.descendants().forEach(ProcessHandle::destroyForcibly);
					handle.destroyForcibly();
				});
	}

	private static boolean samePath(String a, String b) {
		return WINDOWS ? a.equalsIgnoreCase(b) : a.equals(b);
	}

	/** Las funciones de Windows para los trabajos, cargadas solo en Windows y la primera vez que hacen falta. */
	private static final class Jobs {
		static final int PROCESS_TERMINATE = 0x0001;
		static final int PROCESS_SET_QUOTA = 0x0100;
		static final int JOB_OBJECT_EXTENDED_LIMIT_INFORMATION = 9;
		static final int JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE = 0x2000;
		/** Tamaño de JOBOBJECT_EXTENDED_LIMIT_INFORMATION en 64 bits, y dónde van sus LimitFlags. */
		static final int INFO_SIZE = 144;
		static final int LIMIT_FLAGS_OFFSET = 16;

		static final Api API = Native.load("kernel32", Api.class);
		/** Se queda abierto mientras dure el juego: al cerrarse el juego, Windows lo cierra y cierra lo de dentro. */
		private static Pointer job;
		private static boolean tried;

		static synchronized Pointer job() {
			if (tried) return job;
			tried = true;
			Pointer created = API.CreateJobObjectW(null, null);
			if (created == null) return null;
			Memory info = new Memory(INFO_SIZE);
			info.clear();
			info.setInt(LIMIT_FLAGS_OFFSET, JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE);
			if (!API.SetInformationJobObject(created, JOB_OBJECT_EXTENDED_LIMIT_INFORMATION, info, INFO_SIZE)) {
				API.CloseHandle(created);
				return null;
			}
			job = created;
			return job;
		}

		interface Api extends Library {
			Pointer CreateJobObjectW(Pointer attributes, WString name);

			boolean SetInformationJobObject(Pointer job, int infoClass, Pointer info, int length);

			Pointer OpenProcess(int access, boolean inherit, int pid);

			boolean AssignProcessToJobObject(Pointer job, Pointer process);

			boolean CloseHandle(Pointer handle);
		}
	}
}
