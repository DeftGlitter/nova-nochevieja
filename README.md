# N.O.V.A. Nochevieja

Juego de misterio para una cena de Nochevieja: dos equipos, seis claves y una mayordoma de porcelana que habla, se anima y juzga. App Android para móviles Huawei con EMUI o HarmonyOS 4 (Android 9 o posterior, ARM de 64 bits). No necesita servicios de Google.

Cada partida reparte al azar culpable y código. El panel del anfitrión permite volver al caso original.

## Instalar

1. Descarga el APK desde la [rama apk](https://github.com/DeftGlitter/nova-nochevieja/tree/apk) en el móvil y ábrelo.
2. Permite instalar aplicaciones de esa fuente cuando el sistema lo pida.
3. Opcional: Anfitrión, Soy el anfitrión, Cerebro local, Descargar (3,3 GB, una sola vez; requiere 6 GB de RAM o más, mejor 8).

HarmonyOS NEXT / HarmonyOS 5 no ejecuta APK.

## Cómo funciona

- **Interfaz:** `web/index.html`, con la cara en SVG, las reglas del juego y el agente.
- **Reglas:** deciden claves, acusaciones y preguntas conocidas, al instante.
- **Cerebro (opcional):** Gemma 4 E2B con llama.cpp, en un proceso local que solo escucha en 127.0.0.1. Atiende la conversación y las preguntas que las reglas no entienden. No recibe ni el culpable ni el código.
- **Voz:** Piper (`es_ES-sharvard`) con sherpa-onnx, sin conexión.

Internet solo se usa para descargar el modelo.

## Compilar

Requiere JDK 17 o posterior, Gradle 8.9 o posterior, Android SDK 34 y `binutils-aarch64-linux-gnu`.

```bash
./preparar.sh
```

Si cambias `web/index.html`, regenera la versión para WebView antiguos:

```bash
node web/compilar.mjs
```

```bash
keytool -genkeypair -keystore nova.jks -alias nova -keyalg RSA -keysize 2048 -validity 20000 -storepass nochevieja -keypass nochevieja -dname "CN=NOVA"
```

```bash
gradle assembleRelease
```

Un APK firmado con otra clave no actualiza al anterior: hay que desinstalarlo primero.

## Componentes de terceros

llama.cpp (MIT), sherpa-onnx (Apache 2.0), ONNX Runtime (MIT), espeak-ng (GPL 3), Gemma 4 (Apache 2.0), voz Sharvard (CC BY 3.0, Universidad de Edimburgo), tipografías Alegreya Sans y Limelight (OFL).
