# FreedomClient

Cliente de Minecraft **1.21.11** y **26.2** hecho como mod de [Fabric](https://fabricmc.net/).

## Rendimiento

FreedomClient está pensado para dar el máximo de FPS. Trae integrados estos mods (no hace falta instalarlos aparte):

| Mod | Qué mejora |
|---|---|
| [Sodium](https://modrinth.com/mod/sodium) | Motor de renderizado nuevo: suele multiplicar los FPS |
| [Lithium](https://modrinth.com/mod/lithium) | Optimiza la física, la IA de mobs y la lógica del juego |
| [FerriteCore](https://modrinth.com/mod/ferrite-core) | Reduce mucho el uso de memoria RAM |
| [ImmediatelyFast](https://modrinth.com/mod/immediatelyfast) | Acelera el dibujado de HUD, texto, mapas y entidades |
| [More Culling](https://modrinth.com/mod/moreculling) | No dibuja caras de bloques que no se ven (hojas, cristal...) |
| [C2ME](https://modrinth.com/mod/c2me-fabric) | Genera y carga chunks con todos los núcleos en un jugador (versión alpha) |
| [Krypton](https://modrinth.com/mod/krypton) | Red más ligera y rápida |
| [Sodium Extra](https://modrinth.com/mod/sodium-extra) | Más opciones de vídeo sobre Sodium |

También van incluidos [Continuity](https://modrinth.com/mod/continuity) (texturas conectadas),
[Debugify](https://modrinth.com/mod/debugify) (arregla bugs de vanilla), [Mouse Tweaks](https://modrinth.com/mod/mouse-tweaks)
(mejores controles del inventario) y [Fast IP Ping](https://modrinth.com/mod/fast-ip-ping) (lista de servidores más rápida).

Además, en la ClickGUI hay un botón **"Optimizar ajustes para FPS"** (FPS Optimizer). Desactiva VSync, las nubes,
las sombras de entidades, la mezcla de biomas, la viñeta, el fundido de chunks, el desenfoque de los menús y el
filtrado de texturas, pone hojas rápidas y actualización de chunks en hilos, quita el límite de FPS (y lo baja
estando AFK y con un menú abierto), deja la distancia de simulación en 8 como mucho, pone las partículas al mínimo
y aplica las opciones más rápidas de Sodium y Sodium Extra.

Otros mods de rendimiento propios: **Particle Limiter** (tope de partículas a la vez y quitar las más pesadas:
romper bloques, explosiones, lluvia, pociones, ambiente) y **Process Priority** (en Windows sube la prioridad del
proceso del juego a Alta para que los programas en segundo plano le quiten menos CPU) y **Chunk Preloader** (en
mundos de un jugador genera por adelantado los chunks de alrededor para que después no haya que generarlos).
En el menú, todos los mods de optimización están al final, en la sección **Optimization**.

Otras funciones destacadas:

- **Custom F3**: pantalla F3 limpia con el estilo del cliente (FPS, coordenadas, dirección, bioma, luz, hora,
  velocidad, mobs cerca, bloque apuntado y memoria) y opción de ocultar el HUD del cliente con F3 abierto.
- **Gap Counter**: las manzanas de oro y de Notch llevan dibujado el número de la pila (contorno claro = muchas,
  oscuro = pocas) para ver cuántas le quedan al rival; con vista previa en sus ajustes.
- **Tag**: tu nombre con degradado (Angel Devil, Neon, Ice, Toxic, Galaxy, Gold, Blood, Rainbow) sobre tu cabeza y
  en el Tab.
- **Hit Particles**: plumas, copos de nieve y calabazas pixel 3D que giran (o descargas Neon), distintas para golpe
  normal y crítico, y se pueden mezclar.
- **Client Screens → Other menus**: pausa, opciones, un jugador y multijugador con el fondo y los botones del tema.
- **Mouse Tweaks** se puede desactivar para los servidores que no lo permiten.

Licencias de los mods integrados: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Funciones

Abre el menú de módulos (ClickGUI) con **Shift derecho**.

| Módulo | Categoría | Tecla | Descripción |
|---|---|---|---|
| Watermark | HUD | — | Nombre y versión del cliente con color arcoíris |
| FPS | HUD | — | Fotogramas por segundo |
| Ping | HUD | — | Latencia con el servidor |
| Coordinates | HUD | — | Coordenadas XYZ y dirección |
| Keystrokes | HUD | — | W A S D, clics y espacio en pantalla |
| ArmorStatus | HUD | — | Armadura, objeto en mano y durabilidad |
| ModuleList | HUD | — | Lista de módulos activos (arriba a la derecha) |
| Fullbright | Render | G | Ilumina todo |
| Zoom | Render | C (mantener) | Zoom con cámara suave |
| ToggleSprint | Movimiento | V | Corre sin mantener la tecla |
| Borderless Fullscreen | Utility | — | En Windows, la pantalla completa (F11) es una ventana sin bordes: los programas de clips (Spectre, OBS, Game Bar) graban el juego, el ratón se ve en los menús y Alt+Tab es instantáneo |

Todas las teclas se pueden cambiar en *Opciones → Controles → Asignación de teclas → FreedomClient*.
Los módulos activados se guardan en `config/freedomclient.json`.

## Descarga

**[⬇ Descargar FreedomClient-1.21.11.jar](https://github.com/rippipupil/FreedomClient/releases/download/latest/FreedomClient-1.21.11.jar)** ·
**[⬇ Descargar FreedomClient-26.2.jar](https://github.com/rippipupil/FreedomClient/releases/download/latest/FreedomClient-26.2.jar)**
(siempre es la última versión compilada)

## Launcher

**[⬇ Descargar FreedomClient Launcher para Windows](https://github.com/rippipupil/FreedomClient/releases/download/launcher/FreedomClient-Launcher-Setup.exe)**
([versión portable](https://github.com/rippipupil/FreedomClient/releases/download/launcher/FreedomClient-Launcher-Portable.exe))

El launcher instala Minecraft (1.21.11 o 26.2), Fabric, Java (21 o 25) y FreedomClient él solo y los mantiene actualizados.
Cada perfil elige su versión de Minecraft en Perfiles → Minecraft version. Las dos versiones usan la misma carpeta del
perfil, así que la configuración de FreedomClient y de los mods, las opciones, las teclas, los servidores y los packs
son los mismos en las dos; solo los mods externos van aparte (`mods` para 1.21.11 y `mods-26.2` para 26.2).
Tiene perfiles (cada uno con su carpeta `.minecraft`, sus mods externos y su servidor para entrar directo),
botones para abrir la carpeta del juego y el log, Discord Rich Presence y ajustes de RAM y Java.
Por defecto, **Launch** prepara FreedomClient en el launcher oficial de Minecraft (Fabric, un perfil "FreedomClient"
con tus mods, la RAM y los flags de Java optimizados) y lo abre con ese perfil elegido: solo hay que darle a Jugar,
y el inicio de sesión es el de Mojang. En Configuración → Launch with se puede cambiar a lanzar directamente desde
FreedomClient (necesita el ID de aplicación de Azure para el login de Microsoft).
Para llevar tu configuración a otro PC: en Perfiles, **Export** guarda el perfil en un archivo `.fcprofile`
(opciones y teclas de Minecraft, la configuración de todos los mods, la lista de servidores y, si quieres, los mods,
resource packs y shaders; nunca los mundos) y en el otro PC **Import** (o arrastrar el archivo a la ventana) lo
crea como un perfil nuevo.
Viene configurado para gastar lo mínimo: memoria automática según tu PC, G1 afinado para que no haya tirones,
opciones del juego pensadas para FPS y el launcher se cierra al empezar la partida.
Al abrirse enseña una pantalla de carga que busca la última versión del launcher y, si la hay, la descarga,
la pone en su sitio y se vuelve a abrir sola. En Configuración → Theme se elige el tema: **Angel Devil**
(atardecer) o **Neon** (noche con tormenta eléctrica), que cambia colores, logo y fondo de toda la app.

Código en [`launcher/`](launcher): `core` (Rust: descargas, instalación y lanzamiento) y `app` (Tauri + la interfaz en `ui`).

## Instalación manual

1. Instala [Fabric Loader](https://fabricmc.net/use/installer/) para Minecraft 1.21.11 o 26.2.
2. Pon `FreedomClient-1.21.11.jar` (o `FreedomClient-26.2.jar`) en `.minecraft/mods`. Fabric API y los mods de rendimiento ya van dentro.
3. Si ya tenías Sodium, Lithium, etc. en la carpeta `mods`, puedes borrarlos: Fabric usará la versión más nueva de cada uno.

Consejo: dale 4 GB de RAM al juego (`-Xmx4G` en los argumentos de Java del launcher). Más memoria no da más FPS.

## Compilar

Requiere Java 21 (y Java 25 para la versión de 26.2).

```sh
./gradlew build                      # 1.21.11: el .jar queda en build/libs/
./gradlew runClient                  # abre Minecraft 1.21.11 con el cliente para probarlo
./gradlew -p versions/26.2 build     # 26.2: el .jar queda en versions/26.2/build/libs/
```

El código es el mismo para las dos versiones (`src/main`). La de 26.2 (`versions/26.2`) lo adapta al compilar:
los cambios de nombre de `versions/26.2/renames.txt`, los bloques `//#if MC >= 26.2 ... //#else ... //#endif` del
propio código (en 1.21.11 son solo comentarios) y los pocos ficheros que tiene propios en `versions/26.2/src/main`.
Los mixins que solo existen en una versión los elige `FreedomMixinPlugin`.

Cada push también se compila en GitHub Actions y el `.jar` queda como artefacto de la ejecución.

## Añadir un módulo

1. Crea una clase que extienda `Module` (o `TextHudModule` para una línea de texto en el HUD) en `src/main/java/com/freedomclient/module/...`.
2. Sobrescribe `onTick`, `onEnable` y/o `onDisable`.
3. Regístrala en el constructor de `ModuleManager`.
