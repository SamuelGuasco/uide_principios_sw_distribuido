# MovieChallenge

## 1. Descripción general del proyecto

MovieChallenge es nuestro proyecto de Aprendizaje Autónomo 2 (AA2) para la asignatura **Principios de Sistemas de Software Distribuido**, de quinto semestre de Ingeniería de Software en la Universidad Internacional del Ecuador (UIDE).

Desarrollamos una aplicación cliente-servidor en Java para reconocer personajes de películas a partir de imágenes y pistas. La modalidad TCP permite jugar partidas de 60 segundos, obtener puntos y consultar una clasificación persistente. La modalidad UDP es una versión reducida: consulta los personajes disponibles y solicita una imagen por nombre o alias, sin partidas ni puntuación.

Utilizamos un protocolo JSON propio en ambos transportes y clientes gráficos Java Swing con FlatLaf. Comprobamos la ejecución local y la comunicación entre un cliente Windows 11 y un servidor Ubuntu Server en VMware. Además, analizamos el tráfico con Wireshark para relacionar el comportamiento de la aplicación con los mensajes enviados por la red.

## 2. Objetivos

- Implementar comunicación cliente-servidor mediante sockets TCP y datagramas UDP.
- Comparar un flujo de bytes orientado a conexión con el envío independiente de datagramas.
- Diseñar mensajes JSON con tipos, campos, correlación de solicitudes y errores definidos.
- Separar las reglas del juego, el transporte y la interfaz gráfica en módulos Java.
- Utilizar Gradle para compilar, ejecutar y probar el proyecto.
- Validar la interoperabilidad entre Windows y Linux y observar el tráfico con Wireshark.

## 3. Checklist de requisitos

- [x] Proyecto organizado en módulos `common`, `tcp` y `udp`.
- [x] Configuración Gradle y tareas para los dos servidores y los dos clientes.
- [x] Parámetros predeterminados: clientes en `localhost` y puerto `8080`.
- [x] README con descripción, instrucciones, checklist y protocolo integrado.
- [x] Diagrama UML principal en SVG.
- [x] Mensajes JSON con cabecera, payload, versión, identificadores y errores explícitos.
- [x] Conexión inicial, interacción, repetición de partida y cierre de conexión TCP.
- [x] Comandos `guess`, `more` y `next`, con cuatro pistas por personaje.
- [x] Temporizador de 60 segundos, victoria con tres personajes distintos e imágenes de resultado.
- [x] Puntuación según intentos, clasificación visible y persistencia JSON.
- [x] Validación de entradas y manejo de errores de comunicación.
- [x] UDP reducido para intercambio de nombre e imagen, con catálogo remoto.
- [x] Ejecución remota Windows–Ubuntu y evidencia de tráfico TCP/UDP.
- [ ] Video de demostración: grabación y enlace pendientes.

Los permisos de reutilización de las seis imágenes de personajes están pendientes de verificación, como indicamos en [img/CREDITS.md](img/CREDITS.md).

## 4. Estructura del proyecto

Organizamos el repositorio `Autonomo2` con `CapturasAA2` y `MovieChallenge` como directorios hermanos:

```text
Autonomo2/
├── CapturasAA2/                     # 35 capturas PNG de la práctica
└── MovieChallenge/
    ├── common/
    │   ├── src/main/java/ec/edu/uide/moviechallenge/common/
    │   │   ├── protocol/
    │   │   ├── transport/
    │   │   ├── catalog/
    │   │   ├── image/
    │   │   └── game/
    │   ├── src/test/java/
    │   └── build.gradle
    ├── tcp/
    │   ├── src/main/java/ec/edu/uide/moviechallenge/tcp/
    │   │   ├── client/
    │   │   └── ui/
    │   ├── src/test/java/
    │   └── build.gradle
    ├── udp/
    │   ├── src/main/java/ec/edu/uide/moviechallenge/udp/
    │   │   ├── client/
    │   │   └── ui/
    │   ├── src/test/java/
    │   └── build.gradle
    ├── data/characters.json
    ├── img/                        # Seis personajes, victoria, derrota y créditos
    ├── docs/
    │   └── uml/
    │       └── MovieChallenge-UML.svg
    ├── .gitignore
    ├── build.gradle
    ├── settings.gradle
    └── README.md
```

Las cachés `.gradle/` y `.gradle-user-home/`, los directorios `build/`, los originales de `personajes/` y los datos de ejecución `data/leaderboard*` están excluidos por el `.gitignore` de MovieChallenge.

El archivo de despliegue `MovieChallenge-deploy.tar.gz`, el ZIP del starter y su copia extraída no son dependencias de ejecución. Al estar fuera de MovieChallenge, no quedan cubiertos por su `.gitignore`; los excluimos de la selección de archivos para publicación.

## 5. Requisitos técnicos

| Elemento | Configuración utilizada |
| --- | --- |
| Java | JDK 21; Gradle configura toolchain y compilación para Java 21. |
| Gradle | Instalación independiente; versión verificada en la práctica: 9.9.1. No incluimos wrapper. |
| JSON | `org.json:json:20260814`, exportado por `common`. |
| Interfaz | Swing e ImageIO del JDK; `com.formdev:flatlaf:3.8` en TCP y UDP. |
| Pruebas | JUnit Jupiter 5.13.4, BOM y launcher de JUnit Platform. |
| Dependencias | Descargadas de Maven Central durante la primera construcción. |
| Codificación | UTF-8 explícito en compilación, documentación Java, JSON y tareas JavaExec. |
| Entornos verificados | Windows 11; Ubuntu Server con Java 21 y Gradle 9.9.1. |

En Windows utilizamos Eclipse Temurin 21.0.13; en Ubuntu, OpenJDK 21.0.13. Los clientes necesitan un escritorio gráfico. Los servidores y las pruebas automatizadas pueden ejecutarse sin pantalla; no es necesario abrir una GUI en Ubuntu Server.

Para cambiar de equipo debemos conservar `data/characters.json` y `img/` junto al proyecto. Son recursos externos: no se incluyen dentro del JAR. La raíz puede configurarse con `-Presources`. El cliente recibe las imágenes por red y no necesita consultar el catálogo local para jugar.

## 6. Compilación y ejecución

### Preparación

Ejecutar desde `MovieChallenge`. Si la terminal está en la raíz del repositorio:

```powershell
cd MovieChallenge
java -version
gradle --version
```

Opcionalmente, en PowerShell podemos mantener la caché de Gradle dentro del proyecto y preparar la consola UTF-8:

```powershell
$env:GRADLE_USER_HOME = Join-Path $PWD ".gradle-user-home"
chcp 65001
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)
$OutputEncoding = [Console]::OutputEncoding
```

En Bash, la variable equivalente para la caché es:

```bash
export GRADLE_USER_HOME="$PWD/.gradle-user-home"
```

### Compilar y probar

Estos comandos funcionan desde PowerShell o Bash:

```text
gradle clean build --console=plain --no-daemon
gradle :common:test :tcp:test :udp:test --console=plain --no-daemon
```

`build` ya incluye las pruebas de los tres módulos; el segundo comando permite solicitarlas explícitamente. Gradle puede indicar `UP-TO-DATE` si no hay cambios. Los informes se generan en `common/build/reports/tests/test/`, `tcp/build/reports/tests/test/` y `udp/build/reports/tests/test/`.

Cerramos clientes y servidores antes de `clean`, porque Windows puede mantener abiertos los JAR utilizados. Si el daemon falla al acceder a dependencias o iniciar Java, con las aplicaciones cerradas podemos ejecutar `gradle --stop` y repetir el comando con `--no-daemon`.

### Ejecución local TCP

Abrir una terminal para el servidor:

```text
gradle runTcpServer --console=plain --no-daemon
```

En otra terminal, también situada en MovieChallenge:

```text
gradle runTcpClient --console=plain --no-daemon
```

El cliente usa `localhost:8080`. Introducimos el nombre y pulsamos **Conectar**; el reloj empieza al pulsar **Comenzar partida**.

### Ejecución local UDP

En terminales independientes:

```text
gradle runUdpServer --console=plain --no-daemon
```

```text
gradle runUdpClient --console=plain --no-daemon
```

También utiliza `localhost:8080`. La ventana consulta el catálogo automáticamente; la imagen se solicita mediante **Buscar personaje** o Enter.

TCP y UDP pueden usar simultáneamente el número 8080 porque pertenecen a transportes diferentes. Cada proceso debe ejecutarse en su propia terminal.

### Ejecución remota Windows–Ubuntu

En la práctica utilizamos la red VMware VMnet1: Windows con `192.168.239.1` y Ubuntu con `192.168.239.20`. Estas direcciones corresponden al laboratorio y pueden cambiar en otro entorno.

Con el proyecto ya copiado y Java/Gradle disponibles, ejecutar en Ubuntu:

```bash
cd ~/PSSD/Autonomo2/MovieChallenge
gradle clean build --console=plain --no-daemon
gradle runTcpServer --console=plain --no-daemon
```

Desde Windows, en MovieChallenge:

```powershell
Test-NetConnection -ComputerName 192.168.239.20 -Port 8080
gradle runTcpClient "-Phost=192.168.239.20" --console=plain --no-daemon
```

Para UDP, iniciar el servidor en otra terminal Ubuntu:

```bash
cd ~/PSSD/Autonomo2/MovieChallenge
gradle runUdpServer --console=plain --no-daemon
```

Y ejecutar el cliente Windows:

```powershell
gradle runUdpClient "-Phost=192.168.239.20" --console=plain --no-daemon
```

`Test-NetConnection -Port` comprueba TCP, no valida UDP. Para UDP comprobamos la recepción de una imagen y el tráfico capturado. Ambos equipos necesitan conectividad y permiso de paso del transporte correspondiente en el puerto utilizado. Los servidores enlazan las interfaces locales; `-Phost` configura el destino del cliente, no la dirección de enlace del servidor.

### Host, puerto y recursos personalizados

Ejemplos con puerto 9090; ejecutar cada proceso en una terminal independiente:

```text
gradle runTcpServer "-Pport=9090" --console=plain --no-daemon
gradle runTcpClient "-Phost=127.0.0.1" "-Pport=9090" --console=plain --no-daemon

gradle runUdpServer "-Pport=9090" --console=plain --no-daemon
gradle runUdpClient "-Phost=192.168.239.20" "-Pport=9090" --console=plain --no-daemon
```

En el último ejemplo, el servidor UDP debe estar ejecutándose en Ubuntu. Las propiedades son independientes: omitir `-Phost` mantiene localhost; omitir `-Pport` mantiene 8080. En PowerShell pasamos la propiedad completa entre comillas, especialmente con direcciones numéricas.

Para un servidor cuyos recursos estén en otro directorio:

```powershell
$resourceRoot = (Resolve-Path ".").Path
gradle runTcpServer "-Presources=$resourceRoot" --console=plain --no-daemon
```

La misma propiedad funciona con `runUdpServer`; la raíz debe contener `data/characters.json` e `img/`.

### Cierre ordenado

En la consola de cada servidor escribir `salir` y pulsar Enter. También se dispone del cierre mediante Ctrl+C y un hook de apagado de la JVM. En TCP cerramos sockets y temporizadores e intentamos completar la escritura pendiente de clasificación. Un EOF de la consola no detiene por sí solo el servidor.

Los clientes se cierran mediante **Salir** o la X. En TCP intentamos enviar `quit` y recibir `bye` antes de liberar la conexión. En UDP cancelamos la consulta pendiente y cerramos el socket local; no existe un mensaje de sesión `quit`.

## 7. Funcionamiento del juego

### Modalidad TCP

1. El cliente abre la conexión y presenta al jugador mediante `hello`.
2. El servidor devuelve `welcome` con identidad, duración y clasificación. Revisar esa pantalla no consume tiempo.
3. `start` inicia la partida, baraja el catálogo y envía clasificación y primer reto.
4. Cada reto muestra una imagen y una de las cuatro pistas del personaje.
5. Ganamos al reconocer **tres personajes distintos** antes del vencimiento. Si se agota el tiempo, recibimos una derrota con su imagen.
6. `restart` inicia otra partida en la misma conexión y con el mismo nombre. `quit` termina la sesión.

| Acción en la interfaz | Comando | Resultado |
| --- | --- | --- |
| Adivinar o Enter | `guess` | Evalúa la respuesta; si es correcta, avanza o termina la partida. |
| Más pistas | `more` | Muestra la siguiente pista del mismo personaje. |
| Siguiente personaje | `next` | Cambia a otro personaje no resuelto. |
| Volver a jugar | `restart` | Reinicia puntuación, intentos, pistas y selección. |
| Salir | `quit` | Confirma la despedida y cierra la conexión. |

El catálogo contiene Darth Vader, Harry Potter, Jack Sparrow, Iron Man, Batman y Shrek. Aceptamos sus nombres canónicos y los alias declarados: Anakin Skywalker, Capitán Jack Sparrow, Tony Stark y Bruce Wayne. Normalizamos mayúsculas, acentos y espacios repetidos; no corregimos errores ortográficos ni hacemos búsqueda aproximada.

La selección prioriza personajes que aún no se han mostrado. Si volvemos a uno que habíamos saltado, conserva sus fallos y la pista alcanzada. Los personajes acertados quedan excluidos de la selección y no vuelven a puntuar. Al agotarse las cuatro pistas, el protocolo responde `NO_MORE_HINTS`; la GUI deshabilita el botón correspondiente.

El servidor controla el plazo con reloj monotónico y puede enviar la derrota aunque el cliente no haga nada. La cuenta atrás de la GUI es una estimación sincronizada con los mensajes: llegar a cero bloquea acciones y espera el resultado del servidor. No decide por sí misma una victoria o derrota.

Las pistas públicas filtran menciones literales de nombres y alias. Por ejemplo, la última pista de Iron Man se transmite como «Mi verdadero nombre es [identidad oculta].», conservando el catálogo original.

### Modalidad UDP reducida

Implementamos un explorador de imágenes independiente del juego. Al abrir la ventana, el cliente envía `catalog_request` y recibe los nombres canónicos ordenados alfabéticamente. Seleccionar uno solo completa el campo de texto; no descarga una imagen.

**Buscar personaje** o Enter envía `image_request`. El servidor responde con metadatos y fragmentos JSON de la imagen JPEG. El cliente solo muestra la imagen después de reconstruirla y validarla.

Podemos escribir alias manualmente. Un nombre inexistente produce un error controlado. Si falla el catálogo, la búsqueda manual queda disponible; podemos reintentar la lista. Una actualización fallida conserva la última lista recibida. El catálogo remoto refleja la instantánea cargada al iniciar el servidor, no una recarga automática del archivo en disco.

UDP no utiliza identidad de jugador, partidas, clasificación, puntos ni temporizador de juego. Su timeout limita una consulta de red.

## 8. Diagrama UML principal

![Diagrama UML principal de MovieChallenge](docs/uml/MovieChallenge-UML.svg)

[Ver SVG a tamaño completo](docs/uml/MovieChallenge-UML.svg)

El diagrama presenta las doce clases principales y omite auxiliares para facilitar la lectura:

- **TCP:** `TcpGameServer` atiende conexiones y crea una `GameSession` por cliente. `ClientController` coordina las acciones y `TcpConnection` gestiona la comunicación.
- **Common:** reúne protocolo, catálogo, imágenes, transporte, reglas y clasificación. `GameSession` está en este módulo aunque se utiliza para el juego TCP. La consulta del catálogo desde la sesión pasa por `GameResources`, omitido en la vista principal.
- **UDP:** `UdpImageServer` consulta el catálogo y fragmenta imágenes; `UdpImageClient` solicita datos y utiliza el reagrupador compartido.

Ambos módulos dependen de `common`; no existe una dependencia directa entre TCP y UDP. Las interfaces Swing se actualizan en el hilo de eventos y las operaciones de red se realizan fuera de él.

## 9. Protocolo de comunicación JSON

### 9.1. Sobre, cabeceras y correlación

Todos los mensajes se serializan en UTF-8. Ejemplo completo de presentación TCP:

```json
{
  "header": {
    "version": "1.0",
    "type": "hello",
    "requestId": "d7568f92-084a-4d47-9d3f-60f8c8ed10e2"
  },
  "payload": {
    "playerName": "Jugador"
  }
}
```

| Campo | Tipo | Regla |
| --- | --- | --- |
| `header` | Objeto | Obligatorio. |
| `header.version` | Cadena | Solo `"1.0"`. |
| `header.type` | Cadena | Tipo exacto en minúsculas; distingue mayúsculas. |
| `header.requestId` | Cadena | UUID canónico en minúsculas. |
| `payload` | Objeto | Obligatorio; `{}` si la operación no necesita campos. |

Cada solicitud genera un UUID. Las respuestas conservan ese `requestId`; varias respuestas de un comando usan el mismo UUID. Un resultado espontáneo del servidor utiliza uno nuevo. `transferId` identifica una transferencia UDP concreta y es distinto del identificador de solicitud.

El parser utiliza modo estricto, rechaza JSON mal formado, claves duplicadas, contenido adicional y UTF-8 inválido, con profundidad máxima 64. `Protocol` valida el sobre y los payloads comunes de error y fragmento; las sesiones, servidores y clientes validan los demás campos según la operación. Los campos adicionales generalmente se permiten; el catálogo UDP exige un payload de solicitud vacío y su cliente exige una respuesta con únicamente `characters`.

Los campos requeridos no admiten ausencia, `null` ni tipos incompatibles. `playerName` admite hasta 40 puntos de código y `characterName`, hasta 100, medidos antes de condensar espacios. Se rechazan textos vacíos y controles que no sean espacios; las tabulaciones y saltos de línea admitidos se normalizan como espacios.

### 9.2. Solicitudes implementadas

| Tipo | Transporte y payload | Respuestas normales |
| --- | --- | --- |
| `hello` | TCP: `playerName` (cadena). | `welcome`. |
| `start` | TCP: `{}`. | `leaderboard_result`, después `challenge`. |
| `guess` | TCP: `characterName` (cadena). | `guess_result`; si acierta, después `challenge` o `game_result`. |
| `more` | TCP: `{}`. | `challenge`. |
| `next` | TCP: `{}`. | `challenge` de otro personaje sin resolver. |
| `leaderboard` | TCP: `{}`. | `leaderboard_result`. |
| `restart` | TCP: `{}`. | `leaderboard_result`, después `challenge`. |
| `quit` | TCP: `{}`. | `bye` y cierre. |
| `image_request` | TCP: `{}`, imagen del reto actual. | `image_response` con Base64. |
| `image_request` | UDP: `characterName` (cadena), nombre o alias. | `image_response` con metadatos y varios `image_chunk`. |
| `catalog_request` | Solo UDP: `{}` obligatorio. | `catalog_response`. |

Todas las solicitudes pueden producir `error` cuando se detecta una condición inválida. La GUI TCP recibe la clasificación al conectar, iniciar y finalizar; `leaderboard` e `image_request` también están implementados en el servidor, aunque no necesitan botones independientes.

Estados TCP:

| Estado | Comandos admitidos |
| --- | --- |
| `CONNECTED` | `hello`, `quit`. |
| `READY` | `start`, `leaderboard`, `quit`. |
| `PLAYING` | `guess`, `more`, `next`, `image_request`, `leaderboard`, `quit`. |
| `FINISHED` | `restart`, `leaderboard`, `quit`. |
| `CLOSED` | Ninguno; sesión cerrada. |

Si llega una acción después del plazo, el servidor primero resuelve el vencimiento y después evalúa el comando en el estado resultante. Una respuesta válida pero equivocada en TCP produce `guess_result.correct: false`, incluso si el nombre no existe en el catálogo. El error `CHARACTER_NOT_FOUND` corresponde a la búsqueda UDP.

### 9.3. Respuestas y campos de salida

Los campos de progreso son `score` (entero, 0–300), `correctGuesses` (entero, 0–3) y `remainingSeconds` (entero, 0–60).

| Tipo | Payload implementado |
| --- | --- |
| `welcome` | `playerName`, `message` (cadenas), `durationSeconds` (60), `leaderboard` (array). |
| `challenge` | Progreso; `clue` (cadena), `clueNumber` (1–4), `totalClues` (4), `imageMimeType`, `imageBase64` (cadenas). |
| `guess_result` | Progreso; `correct` (booleano), `message` (cadena), `pointsEarned` (entero: 0, 25, 50, 75 o 100). |
| `leaderboard_result` | `entries` (array). |
| `game_result` | Progreso; `result` (`"victory"` o `"defeat"`), `message`, `invitation`, `imageMimeType`, `imageBase64` (cadenas); `playAgain` (true), `leaderboard` (array). |
| `bye` | `message` (cadena). |
| `error` | `code` y `message` (cadenas). |
| `image_response`, TCP | `imageMimeType` (`"image/jpeg"`) e `imageBase64` (cadena con la imagen completa). |
| `image_response`, UDP | `transferId` (UUID), `totalChunks` (entero), `imageMimeType` (`"image/jpeg"`), `imageBytes` (entero: tamaño JPEG). |
| `image_chunk`, UDP | `transferId` (UUID), `chunkIndex`, `totalChunks` (enteros), `data` (segmento Base64). |
| `catalog_response`, UDP | `characters` (array de nombres canónicos). |

Cada entrada pública de `entries` o `leaderboard` contiene `playerName` (cadena), `score` y `correctGuesses` (enteros), y `result` (`"victory"` o `"defeat"`). No se envían los UUID internos de partida, timestamps ni secuencias del archivo persistente.

Las imágenes de retos y resultados TCP usan `imageMimeType: "image/jpeg"`. Los retos no publican nombres, alias, identificadores internos ni rutas de archivos.

Ejemplo completo de respuesta a la presentación anterior, con clasificación inicialmente vacía:

```json
{
  "header": {
    "version": "1.0",
    "type": "welcome",
    "requestId": "d7568f92-084a-4d47-9d3f-60f8c8ed10e2"
  },
  "payload": {
    "playerName": "Jugador",
    "message": "Bienvenido, Jugador",
    "durationSeconds": 60,
    "leaderboard": []
  }
}
```

Ejemplos de adivinanza y respuesta correcta, suponiendo que el reto actual es Iron Man y no hubo errores previos:

```json
{
  "header": {
    "version": "1.0",
    "type": "guess",
    "requestId": "05b28947-c0b7-4ca2-bb84-784d19f0b914"
  },
  "payload": {
    "characterName": "Tony Stark"
  }
}
```

```json
{
  "header": {
    "version": "1.0",
    "type": "guess_result",
    "requestId": "05b28947-c0b7-4ca2-bb84-784d19f0b914"
  },
  "payload": {
    "correct": true,
    "message": "Respuesta correcta.",
    "pointsEarned": 100,
    "score": 100,
    "correctGuesses": 1,
    "remainingSeconds": 48
  }
}
```

El servidor envía a continuación un `challenge` con ese mismo UUID. Los valores de progreso del ejemplo son ilustrativos.

### 9.4. Errores y recuperación de comunicación

| Código | Condición |
| --- | --- |
| `INVALID_JSON` | JSON o codificación UTF-8 inválidos. |
| `INVALID_MESSAGE` | Mensaje incompatible; datagrama fuera de tamaño o catálogo que supera el máximo UDP. |
| `UNSUPPORTED_VERSION` | Versión distinta de 1.0. |
| `UNKNOWN_COMMAND` | Tipo desconocido o no admitido por el servidor correspondiente. |
| `MISSING_FIELD` | Falta un campo obligatorio. |
| `INVALID_FIELD` | Tipo, valor, UUID, longitud o contenido de campo inválido. |
| `INVALID_STATE` | Comando no permitido en el estado actual; también servidor UDP ocupado. |
| `CHARACTER_NOT_FOUND` | Nombre o alias UDP sin coincidencia. |
| `NO_MORE_HINTS` | Ya se han mostrado las cuatro pistas. |
| `INTERNAL_ERROR` | Error interno inesperado manejado por el servidor UDP. |

Ejemplo UDP de nombre inexistente:

```json
{
  "header": {
    "version": "1.0",
    "type": "error",
    "requestId": "c2b2453e-f80e-45c1-b94f-ae6f61368d21"
  },
  "payload": {
    "code": "CHARACTER_NOT_FOUND",
    "message": "No se encontró el personaje solicitado."
  }
}
```

Si el identificador pudo recuperarse y validarse, el error lo conserva. En JSON ilegible, UUID inválido o datagramas sobredimensionados no se puede garantizar esa correlación y se genera otro UUID.

En TCP, un cuerpo completo con JSON inválido permite responder y continuar leyendo la siguiente trama. Una longitud inválida, trama truncada o fallo de socket obliga a cerrar la conexión afectada. Un fallo interno inesperado TCP puede cerrar esa sesión y registrarse localmente; no todos los fallos se convierten en `INTERNAL_ERROR`.

El cliente TCP utiliza un timeout de conexión de **3 segundos** y de respuesta de **8 segundos**, con un comando pendiente. Comprueba UUID, tipo y orden de mensajes; conserva 32 identificadores completados para descartar respuestas tardías. Un `game_result` espontáneo se procesa sin confundirlo con la respuesta de otra solicitud. Datos corruptos, orden incompatible o timeout cierran la conexión con un mensaje controlado; no hay reconexión automática de una partida.

El servidor TCP atiende hasta **ocho clientes simultáneos**, con una sesión independiente por conexión y clasificación compartida. Si no hay plazas, cierra la nueva conexión. Aplica un timeout de lectura de **120 segundos**, por lo que un cliente que permanece sin enviar datos puede ser desconectado incluso en la pantalla de preparación o resultados. Los comandos y el vencimiento se serializan dentro de cada sesión para evitar puntuar dos veces o aceptar un acierto fuera del plazo.

### 9.5. Delimitación TCP e imágenes Base64

TCP transporta un flujo de bytes, por lo que delimitamos cada mensaje así:

```text
[4 bytes: longitud N, entero con signo, big-endian][N bytes de JSON UTF-8]
```

`N` cuenta bytes, no caracteres, y debe estar entre 1 y **5 MiB**. `TcpTransport` usa `DataInputStream.readFully` para completar las lecturas y sincroniza las escrituras de longitud, cuerpo y `flush` sobre el mismo stream.

EOF antes de empezar una trama indica fin entre mensajes; EOF durante la longitud o el cuerpo indica una trama incompleta. Los límites de una trama no tienen por qué coincidir con los segmentos que muestra Wireshark.

Codificamos las imágenes con Base64 estándar, sin saltos de línea y con representación canónica. `ImageUtils` limita la imagen comprimida a **1 MiB**, la cadena Base64 a **1 398 104 caracteres** y las dimensiones a **4 000 000 de píxeles**. Valida el formato y las dimensiones antes de cargar el mapa de píxeles. La utilidad admite PNG/JPEG; los recursos y los flujos de imagen de esta aplicación utilizan JPEG. Base64 representa bytes en texto: no cifra ni comprime la imagen.

### 9.6. UDP: catálogo, fragmentación y reagrupación

Consulta y respuesta del catálogo:

```json
{
  "header": {
    "version": "1.0",
    "type": "catalog_request",
    "requestId": "0df99593-c7ed-4978-a234-f1cb77d3271c"
  },
  "payload": {}
}
```

```json
{
  "header": {
    "version": "1.0",
    "type": "catalog_response",
    "requestId": "0df99593-c7ed-4978-a234-f1cb77d3271c"
  },
  "payload": {
    "characters": ["Batman", "Darth Vader", "Harry Potter", "Iron Man", "Jack Sparrow", "Shrek"]
  }
}
```

Solo se envían nombres canónicos, ordenados con `Collator` español. El catálogo completo debe caber en un datagrama de 1024 bytes; si no cabe, se devuelve `INVALID_MESSAGE`, sin truncarlo ni paginarlo. El cliente exige entre 1 y 100 nombres, cadenas no vacías de hasta 100 puntos de código, sin controles ni duplicados normalizados.

Solicitud de imagen y metadatos correspondientes al tamaño del archivo actual de Shrek:

```json
{
  "header": {
    "version": "1.0",
    "type": "image_request",
    "requestId": "44566eb5-5252-49b2-aeef-70d7c4e11e86"
  },
  "payload": {
    "characterName": "Shrek"
  }
}
```

```json
{
  "header": {
    "version": "1.0",
    "type": "image_response",
    "requestId": "44566eb5-5252-49b2-aeef-70d7c4e11e86"
  },
  "payload": {
    "transferId": "759d1505-4e28-4f4e-9422-cb0a3e35879e",
    "totalChunks": 58,
    "imageMimeType": "image/jpeg",
    "imageBytes": 34797
  }
}
```

Después se envían 58 mensajes `image_chunk`. Este ejemplo muestra el último segmento calculado a partir de ese JPEG con la capacidad actual de `UdpFragments`:

```json
{
  "header": {
    "version": "1.0",
    "type": "image_chunk",
    "requestId": "44566eb5-5252-49b2-aeef-70d7c4e11e86"
  },
  "payload": {
    "transferId": "759d1505-4e28-4f4e-9422-cb0a3e35879e",
    "chunkIndex": 57,
    "totalChunks": 58,
    "data": "iB3dqkkEtKyScuGMYYKQlRKmaCDTZe4jNiYYFsx/lP+p7upDZT/AP/Z"
  }
}
```

El segmento aislado no es una imagen completa y puede cortar un grupo Base64. Primero concatenamos todos los segmentos por índice y después decodificamos. Los UUID del ejemplo son representativos; el servidor crea identificadores nuevos durante la ejecución.

Reglas de transferencia:

- Cada datagrama contiene un **JSON completo de hasta 1024 bytes**, incluidos sobre y payload. El formato mostrado está indentado para leerlo; en la red se serializa sin esa presentación.
- `UdpFragments` calcula la capacidad disponible considerando UUID e índices máximos. Para una longitud Base64 `L` y capacidad `C`, el total es `(L + C - 1) / C` con división entera.
- `chunkIndex` empieza en cero y debe ser menor que `totalChunks`; se permiten entre 1 y **4096 fragmentos**. Todos conservan `requestId`, `transferId` y total.
- `UdpReassembler` agrupa por IP, puerto y `transferId`; comprueba requestId y total. Acepta desorden y duplicados idénticos mientras está pendiente; rechaza contradicciones.
- El cliente admite que los metadatos lleguen después de los fragmentos. Solo completa la búsqueda al tener metadatos y JPEG válidos, tamaño coincidente y todos los índices únicos.
- La utilidad de reagrupación permite **8 transferencias activas por instancia**, limita los caracteres acumulados y vence a los **30 segundos desde el primer fragmento**. La expiración se comprueba al aceptar datos o consultar el estado; no crea un hilo propio.
- Al completar o vencer no conserva historial de transferencias. El cliente, además, limita cada intento a una sola transferencia y descarta su ensamblador al reintentar.
- Servidor y cliente reciben en un buffer de **1025 bytes** para detectar datagramas que excedan el máximo. También solicitudes, metadatos, catálogo y errores deben caber en 1024 bytes.

El servidor tiene un receptor, un trabajador y una cola de 16 solicitudes. Una cola llena produce un error de servidor ocupado. Envía una pausa breve por cada lote de ocho fragmentos para reducir ráfagas, sin implementar control de congestión.

### 9.7. Timeouts, reintentos y diferencias entre transportes

El cliente UDP comprueba el endpoint antes de interpretar el paquete y luego exige el requestId vigente. Descarta respuestas antiguas válidas sin prolongar el plazo. Cada consulta abre su socket y lo cierra al terminar; catálogo e imagen comparten un trabajador y solo puede existir una operación activa.

Cada intento dispone de **1500 ms**, medidos con reloj monotónico. Si faltan metadatos o fragmentos se repite la solicitud completa, hasta **tres intentos en total**, con UUID nuevo y estado de reagrupación nuevo. Son aproximadamente 4,5 segundos de espera nominal de red, además de resolución de nombre y procesamiento. Un error estructurado o una respuesta inválida termina la consulta.

UDP **no garantiza entrega, orden ni ausencia de duplicados**. Los reintentos mejoran la posibilidad de completar una consulta, pero no garantizan éxito. No implementamos ACK por fragmento, retransmisión selectiva, recuperación de datos perdidos, autenticación ni cifrado.

| Aspecto | TCP | UDP |
| --- | --- | --- |
| Uso | Partida y clasificación. | Catálogo y búsqueda de imágenes. |
| Comunicación | Conexión persistente y flujo ordenado de bytes. | Datagramas independientes. |
| Delimitación | Longitud de 4 bytes y cuerpo JSON. | Un JSON completo por datagrama. |
| Imagen | Base64 completo en `imageBase64`. | Metadatos y fragmentos `image_chunk.data`. |
| Estado de aplicación | Identidad y sesión por conexión. | Sin sesión de juego. |
| Errores/pérdidas | Error controlado o cierre según el fallo; sin recuperación automática de partida. | Error controlado o timeout; reintento completo de la consulta. |

La GUI UDP muestra formato, resolución, bytes JPEG, fragmentos únicos/esperados, duración e intentos. «Carga JSON recibida» suma datagramas del endpoint esperado durante la búsqueda, incluidos duplicados y respuestas antiguas; no incluye cabeceras IP/UDP ni paquetes de otros endpoints. No equivale al tamaño JPEG ni al tráfico total de red. La unidad KB de la pantalla corresponde a bytes/1024.

## 10. Sistema de puntuación y marcador persistente

Cada personaje acertado aporta:

```text
puntos = max(25, 100 - 25 × fallosPreviosDelPersonaje)
```

| Fallos previos | Puntos al acertar |
| ---: | ---: |
| 0 | 100 |
| 1 | 75 |
| 2 | 50 |
| 3 o más | 25 |

Una respuesta válida incorrecta incrementa los fallos del personaje, pero no resta puntos ya obtenidos. Una entrada inválida no consume un intento. Pedir pistas o saltar no modifica directamente los puntos. El máximo por partida es **300 puntos** y cada personaje puntúa una sola vez.

`Leaderboard` registra victorias y derrotas, sin registrar abandonos. Cada partida completada tiene un UUID interno y se registra una sola vez. Una misma persona puede tener varias partidas.

La clasificación muestra hasta diez resultados, ordenados por:

1. Puntos descendentes.
2. Aciertos descendentes.
3. Victoria antes que derrota.
4. Nombre normalizado ascendente.
5. Secuencia de registro ascendente.

El punto de entrada `TcpServer` utiliza `LeaderboardStore` para cargar y guardar `data/leaderboard.json`. Los constructores usados en algunas pruebas pueden utilizar clasificación solo en memoria.

Ejemplo ilustrativo del archivo de clasificación:

```json
{
  "version": "1.0",
  "entries": [
    {
      "gameId": "116d34b8-601a-444a-b649-6312d4960a69",
      "playerName": "Jugador",
      "score": 275,
      "correctGuesses": 3,
      "result": "victory",
      "sequence": 0,
      "completedAt": "2026-12-05T17:33:45Z"
    }
  ]
}
```

El archivo conserva todas las partidas; la red publica solo las diez mejores con los cuatro campos públicos. `completedAt` registra la finalización en UTC; `sequence` conserva el último desempate incluso después de reiniciar.

Si el archivo no existe, comenzamos con clasificación vacía. Se crea al guardar el primer resultado. La escritura es asíncrona y serializada: copiamos una instantánea y escribimos un temporal UTF-8 antes de intentar reemplazar atómicamente el archivo. Si no se admite ese movimiento, conservamos un respaldo y utilizamos el reemplazo alternativo.

Un archivo corrupto o incompatible no se sobrescribe: intentamos conservar una copia de recuperación, bloqueamos la persistencia de esa instancia y continuamos en memoria con un aviso. Un error de escritura conserva los resultados en memoria y se informa en consola. Antes de recuperar datos detenemos el servidor, conservamos los originales y restauramos un documento válido; si falta el principal pero existe un respaldo del reemplazo alternativo, se requiere recuperación explícita.

El cierre normal intenta drenar los guardados. **Recibir `game_result` confirma el desenlace, no que la escritura en disco ya haya terminado.** Una caída abrupta puede perder cambios pendientes. El almacén está diseñado para un único proceso servidor por archivo, sin bloqueo entre procesos ni poda automática.

Para comprobar el archivo después de detener el servidor:

```powershell
Get-Content -LiteralPath "data/leaderboard.json" -Encoding UTF8
```

En Ubuntu:

```bash
cat data/leaderboard.json
```

No editamos ese archivo mientras el servidor está activo ni lo incorporamos al repositorio.

## 11. Pruebas y validación

### Pruebas automatizadas

Los informes XML de la ejecución registrada el **29 de noviembre de 2026 en UTC** documentan **308 casos**, sin fallos, errores ni omisiones:

| Módulo | Suites | Casos | Cobertura principal |
| --- | ---: | ---: | --- |
| `common` | 7 | 205 | Catálogo, imágenes, protocolo, tramas TCP, fragmentos UDP, sesiones y persistencia. |
| `tcp` | 7 | 41 | Servidor y conexiones reales, controlador, orden de respuestas, temporizador, fallos y recuperación de clasificación. |
| `udp` | 3 | 62 | Catálogo remoto, imágenes, alias, entradas inválidas, duplicados, pérdidas, reintentos y cancelación. |
| **Total** | **17** | **308** | **Cero fallos, errores y omisiones.** |

Las suites usan JUnit 5 y modo sin pantalla. Las pruebas de red utilizan sockets reales y puertos efímeros; las de persistencia utilizan directorios temporales para no alterar los datos del proyecto.

Entre las comprobaciones están las cuatro pistas, los niveles de puntuación, tres aciertos distintos, vencimiento sin comandos, reinicio, sesiones independientes, tramas incompletas, UTF-8 inválido, escritura concurrente, archivo corrupto y fallo de disco. En UDP cubrimos respuestas desordenadas, metadatos tardíos, duplicados, endpoint incorrecto, UUID antiguos, consulta de catálogo fallida y búsqueda manual posterior.

### Validación manual local y remota

En Windows comprobamos conexión, pistas, salto, respuesta incorrecta, victoria de 300 puntos, derrota por tiempo, reinicio, clasificación y cierre. En UDP verificamos los seis personajes, alias, selector, error por nombre inexistente, servidor ausente y puerto personalizado.

En Ubuntu compilamos y ejecutamos el servidor; Windows actuó como cliente por VMnet1. La captura 22 muestra tareas de compilación y pruebas con `BUILD SUCCESSFUL`, pero no el número de casos de esa ejecución. No atribuimos automáticamente a esa captura el total de los XML locales.

La ejecución remota muestra victoria TCP de 275 puntos, clasificación acumulada y JSON persistido en Ubuntu. Las pruebas automatizadas de persistencia comprueban explícitamente detener y crear otro servidor que recupera los resultados. La captura 17 muestra una clasificación cargada, aunque no muestra por sí sola todo el reinicio del proceso.

En UDP, las capturas 27–32 vinculan el cliente remoto, el envío desde Ubuntu y la recepción de Shrek: **34 797 bytes JPEG y 58 fragmentos**. La búsqueda de Superman muestra un error controlado. Los tiempos de transferencia visibles son observaciones de esas ejecuciones, no garantías de latencia.

### Análisis con Wireshark

Capturamos sobre **VMware Network Adapter VMnet1** y filtramos el puerto 8080:

```text
ip.addr == 192.168.239.20 && tcp.port == 8080
ip.addr == 192.168.239.20 && udp.port == 8080
```

Observamos:

- **Inicio TCP:** SYN del cliente, SYN/ACK del servidor y ACK del cliente, visibles en la captura 33.
- **Intercambio JSON TCP:** `hello`, `welcome`, `start`, clasificación y reto con Base64 mediante Follow TCP Stream, en la captura 34.
- **Terminación TCP:** FIN/ACK en ambos sentidos, en la captura 35. Su filtro muestra FIN o RST y oculta ACK puros; esa imagen no presenta los cuatro segmentos completos del cierre ni los mensajes de aplicación `quit`/`bye`.
- **UDP:** datagramas independientes y, en Follow UDP Stream, `image_request`, metadatos e `image_chunk` con índices y UUID, en las capturas 31–32.

La fragmentación UDP es de la aplicación, no una afirmación de fragmentación IP. El tamaño de trama mostrado por Wireshark incluye cabeceras y puede superar los 1024 bytes de carga JSON. La captura 33 también muestra una retransmisión TCP posterior al handshake; no afirmamos una red sin retransmisiones.

## 12. Evidencias del funcionamiento

Documentamos el funcionamiento mediante **35 capturas PNG** en [CapturasAA2](../CapturasAA2). El índice conserva sus nombres y numeración, desde la preparación del entorno hasta el análisis de red.

| Archivo | Evidencia observada |
| --- | --- |
| [01_Estructura_Codigo_Base.png](../CapturasAA2/01_Estructura_Codigo_Base.png) | Extracción del starter y estructura inicial. |
| [02_Comparacion_SHA256_Codigo_Base.png](../CapturasAA2/02_Comparacion_SHA256_Codigo_Base.png) | Coincidencia de SHA-256 de dos copias del ZIP original. |
| [03_Estructura_y_Compilacion_Gradle.png](../CapturasAA2/03_Estructura_y_Compilacion_Gradle.png) | Módulos y construcción inicial correcta; todavía aparecen pruebas NO-SOURCE. |
| [04_Pruebas_Protocolo_JSON_TCP_UDP.png](../CapturasAA2/04_Pruebas_Protocolo_JSON_TCP_UDP.png) | 63 casos iniciales de protocolo, transporte, imágenes y fragmentos sin incidencias. |
| [05_Recursos_Graficos_Optimizados.png](../CapturasAA2/05_Recursos_Graficos_Optimizados.png) | Ocho JPEG de 400 × 400 y sus tamaños. |
| [06_Pruebas_Catalogo_Personajes.png](../CapturasAA2/06_Pruebas_Catalogo_Personajes.png) | 59 casos de catálogo, junto con las suites comunes previas. |
| [07_Pruebas_Servidor_TCP.png](../CapturasAA2/07_Pruebas_Servidor_TCP.png) | Construcción y pruebas de lógica y servidor TCP. |
| [08_Inicio_Servidor_TCP.png](../CapturasAA2/08_Inicio_Servidor_TCP.png) | Servidor TCP en 8080 y duración anunciada de 60 segundos. |
| [09_Verificacion_Puerto_TCP_8080.png](../CapturasAA2/09_Verificacion_Puerto_TCP_8080.png) | Puerto TCP 8080 en escucha. |
| [10_Pruebas_Cliente_TCP_GUI.png](../CapturasAA2/10_Pruebas_Cliente_TCP_GUI.png) | Suites del cliente, controlador, fallos, orden y cuenta atrás. |
| [11_GUI_Pantalla_Bienvenida.png](../CapturasAA2/11_GUI_Pantalla_Bienvenida.png) | Pantalla inicial con localhost y 8080. |
| [12_GUI_Conexion_y_Clasificacion_Inicial.png](../CapturasAA2/12_GUI_Conexion_y_Clasificacion_Inicial.png) | Cliente conectado y clasificación inicialmente vacía. |
| [13_GUI_Partida_TCP_Activa.png](../CapturasAA2/13_GUI_Partida_TCP_Activa.png) | Reto, pista 1/4, reloj y controles de juego. |
| [14_GUI_Victoria_300_Puntos.png](../CapturasAA2/14_GUI_Victoria_300_Puntos.png) | Victoria local, 300 puntos, tres aciertos y clasificación. |
| [15_GUI_Derrota_Tiempo_Agotado.png](../CapturasAA2/15_GUI_Derrota_Tiempo_Agotado.png) | Derrota por tiempo, imagen y clasificación. |
| [16_Leaderboard_Almacenamiento_JSON.png](../CapturasAA2/16_Leaderboard_Almacenamiento_JSON.png) | Lectura correcta del JSON tras corregir el directorio de trabajo. |
| [17_Leaderboard_Recuperacion_Tras_Reinicio.png](../CapturasAA2/17_Leaderboard_Recuperacion_Tras_Reinicio.png) | Clasificación existente al conectar; no muestra la secuencia completa de reinicio. |
| [18_UDP_Selector_Personajes_Transferencia_Exitosa.png](../CapturasAA2/18_UDP_Selector_Personajes_Transferencia_Exitosa.png) | Selector con seis nombres e imagen de Harry Potter, 25/25 fragmentos. |
| [19_Conectividad_Windows_Ubuntu.png](../CapturasAA2/19_Conectividad_Windows_Ubuntu.png) | Configuración inicial de interfaces, Java y SSH en Ubuntu; todavía sin Gradle. |
| [20_Conexion_Remota_SSH_Ubuntu.png](../CapturasAA2/20_Conexion_Remota_SSH_Ubuntu.png) | Terminal Ubuntu con comprobación de hostname, usuario y directorio. |
| [21_Transferencia_Proyecto_SCP_Windows_Ubuntu.png](../CapturasAA2/21_Transferencia_Proyecto_SCP_Windows_Ubuntu.png) | Transferencia SCP completa y entorno Java/Gradle disponible en Ubuntu. |
| [22_Compilacion_y_Pruebas_Gradle_Ubuntu.png](../CapturasAA2/22_Compilacion_y_Pruebas_Gradle_Ubuntu.png) | Compilación y tareas de pruebas satisfactorias en Ubuntu. |
| [23_Conectividad_TCP_Remota_Puerto_8080.png](../CapturasAA2/23_Conectividad_TCP_Remota_Puerto_8080.png) | Test TCP satisfactorio por VMnet1 e inicio del cliente remoto. |
| [24_Victoria_TCP_Cliente_Windows_Servidor_Ubuntu.png](../CapturasAA2/24_Victoria_TCP_Cliente_Windows_Servidor_Ubuntu.png) | Servidor Ubuntu y victoria de 275 puntos en Windows; reintento tras fallo previo del daemon. |
| [25_Clasificacion_Acumulada_Partidas_TCP_Remotas.png](../CapturasAA2/25_Clasificacion_Acumulada_Partidas_TCP_Remotas.png) | Dos victorias y una derrota; también se observan timeouts de lectura. |
| [26_Persistencia_Clasificacion_JSON_Ubuntu.png](../CapturasAA2/26_Persistencia_Clasificacion_JSON_Ubuntu.png) | JSON con tres resultados tras detener el servidor y aviso de cierre al cliente. |
| [27_Ejecucion_Remota_UDP_Windows_Ubuntu.png](../CapturasAA2/27_Ejecucion_Remota_UDP_Windows_Ubuntu.png) | Servidor UDP en Ubuntu y lanzamiento del cliente hacia la IP remota. |
| [28_Transferencia_Imagen_UDP_Remota_Exitosa.png](../CapturasAA2/28_Transferencia_Imagen_UDP_Remota_Exitosa.png) | Shrek recibido y validado, 58/58 fragmentos y un intento. |
| [29_Manejo_Error_UDP_Personaje_Inexistente.png](../CapturasAA2/29_Manejo_Error_UDP_Personaje_Inexistente.png) | Superman produce error controlado, sin imagen válida. |
| [30_UDP_Remoto_Envio_Fragmentos.png](../CapturasAA2/30_UDP_Remoto_Envio_Fragmentos.png) | Servidor registra 34 797 bytes y 58 fragmentos enviados al cliente Windows. |
| [31_Wireshark_Captura_Datagramas_UDP.png](../CapturasAA2/31_Wireshark_Captura_Datagramas_UDP.png) | Datagramas UDP en VMnet1 con filtro de IP y puerto 8080. |
| [32_Wireshark_Protocolo_JSON_UDP_Base64.png](../CapturasAA2/32_Wireshark_Protocolo_JSON_UDP_Base64.png) | Solicitud, metadatos y fragmentos Base64 correlacionados. |
| [33_Wireshark_TCP_Three_Way_Handshake.png](../CapturasAA2/33_Wireshark_TCP_Three_Way_Handshake.png) | SYN, SYN/ACK y ACK del establecimiento TCP. |
| [34_Wireshark_Protocolo_JSON_TCP_Base64.png](../CapturasAA2/34_Wireshark_Protocolo_JSON_TCP_Base64.png) | Flujo TCP con presentación, inicio, clasificación y reto Base64. |
| [35_Wireshark_TCP_Cierre_Conexion_FIN_ACK.png](../CapturasAA2/35_Wireshark_TCP_Cierre_Conexion_FIN_ACK.png) | FIN/ACK en ambos sentidos; el filtro oculta ACK puros. |

### Capturas representativas

**TCP remoto: cliente Windows y servidor Ubuntu, con victoria de 275 puntos.**

![Victoria TCP entre Windows y Ubuntu](../CapturasAA2/24_Victoria_TCP_Cliente_Windows_Servidor_Ubuntu.png)

**Derrota por agotamiento del tiempo e imagen de resultado.**

![Derrota TCP por tiempo agotado](../CapturasAA2/15_GUI_Derrota_Tiempo_Agotado.png)

**UDP: imagen reconstruida y estadísticas de los 58 fragmentos.**

![Transferencia UDP de Shrek completada](../CapturasAA2/28_Transferencia_Imagen_UDP_Remota_Exitosa.png)

**Wireshark: establecimiento de la conexión TCP.**

![Three-way handshake TCP en VMnet1](../CapturasAA2/33_Wireshark_TCP_Three_Way_Handshake.png)

## 13. Observaciones sobre el código base

Revisamos el directorio extraído y el inventario del ZIP descargado. No encontramos las clases `ClientGui`, `PicturePanel`, `OutputPanel` ni `GridMaker` mencionadas en la consigna.

El material disponible contiene dos ejemplos: `activity1`, con un cliente de consola para operaciones sobre una lista usando JSON y sockets, y `activity2`, con clases cliente/servidor, archivos Protobuf y recursos de texto. Las importaciones Swing presentes en un archivo no constituyen una interfaz gráfica del juego.

Por esa razón desarrollamos nuestra propia interfaz Java Swing. Tomamos los ejemplos de red como referencia, especialmente la separación de mensajes mediante longitud, y adaptamos la solución al juego, al protocolo JSON y a las dos modalidades solicitadas. Esta observación se limita al material que descargamos; no afirmamos que las clases faltantes no existan en otras versiones del curso.

## 14. Video de demostración

**Enlace al video de demostración: pendiente.**

## 15. Conclusiones

Con este proyecto comprendimos que separar la interfaz, el transporte y las reglas facilita probar una aplicación distribuida y localizar errores. En TCP tuvimos que delimitar mensajes y coordinar respuestas con eventos del temporizador; en UDP tuvimos que contemplar pérdidas, duplicados y llegada desordenada sin asumir que los reintentos aseguran la entrega.

El protocolo JSON nos permitió hacer explícitos los campos y errores que intercambian los procesos. La persistencia mostró que terminar una partida y confirmar una escritura en disco son momentos distintos. Finalmente, la comunicación entre Windows y Ubuntu y las capturas de Wireshark nos ayudaron a comprobar la interoperabilidad y a distinguir los mensajes de nuestra aplicación de los mecanismos propios de la red.
