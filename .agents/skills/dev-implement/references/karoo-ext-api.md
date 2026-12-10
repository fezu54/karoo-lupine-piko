# `karoo-ext` (`1.1.9`) Quick Reference

Verified from existing implementations in `app/src/main/kotlin/org/happycode/karoo/lupinepiko/extension/` (`LupinePikoExtension.kt`, `LupineGraphicalDataType.kt`, `LupineRemoteViewsRenderer.kt`) and `app/src/main/res/xml/extension_info.xml`. **Do not unpack `karoo-ext.aar`.**

## 1. Extension Entry Point (`KarooExtension`)

Subclass `KarooExtension(extension = "karoo-lupine-piko", version = BuildConfig.VERSION_NAME)` (`LupinePikoExtension.kt`):
- `override val types: List<DataTypeImpl>` — Register graphical data types (`LupineGraphicalDataType`).
- `override fun startScan(emitter: Emitter<Device>)` — Emit `Device(extension, uid, dataTypes, displayName)` via `emitter.onNext(...)`; clean up scan/coroutines in `emitter.setCancellable { ... }`.
- `override fun connectDevice(uid: String, emitter: Emitter<DeviceEvent>)` — Emit `OnConnectionStatus(ConnectionStatus)` via `emitter.onNext(...)`; tear down BLE manager, command sender, and coroutines in `emitter.setCancellable { ... }`.
- `override fun onBonusAction(actionId: String)` — Handle physical/hardware button actions (`action_toggle_dim`, `action_cycle_mode`, `action_toggle_power`).

Manifest metadata lives in `app/src/main/res/xml/extension_info.xml`:
```xml
<ExtensionInfo
    displayName="@string/extension_name"
    icon="@drawable/ic_launcher_foreground"
    id="karoo-lupine-piko"
    scansDevices="true">
    <DataType ... graphical="true" typeId="lupine-light-control" />
    <DataType ... graphical="true" typeId="lupine-brightness-bar" />
</ExtensionInfo>
```

## 2. Data Fields (`DataTypeImpl` & `ViewEmitter`)

Implemented in `LupineGraphicalDataType.kt`:
- `override fun startStream(emitter: Emitter<StreamState>)`:
  - Emit `StreamState.Streaming(DataPoint(dataTypeId = dataTypeId, values = mapOf(DataType.Field.SINGLE to value)))` when connected, or `StreamState.Searching` when disconnected.
  - Cancel the collection coroutine job in `emitter.setCancellable { job.cancel() }`.
- `override fun startView(context: Context, config: ViewConfig, emitter: ViewEmitter)`:
  - `ViewConfig` exposes `gridSize` (`Pair<Int, Int>`), `viewSize` (`Pair<Int, Int>`), `textSize`, and `preview`.
  - Hide the default header by emitting `emitter.onNext(UpdateGraphicConfig(showHeader = false))`.
  - Build `RemoteViews` via `LupineRemoteViewsRenderer.render(context, lightState, config)` and call `emitter.updateView(views)`.
  - Throttle `updateView` emissions (~950 ms / ~1 Hz) to save Karoo battery, and cancel the coroutine job in `emitter.setCancellable { job.cancel() }`.

## 3. Unit Testing Libraries

Declared in `gradle/libs.versions.toml`:
- `kotest-runner-junit5`
- `kotest-assertions-core`
- `mockk`
- `kotlinx-coroutines-test`

See `app/src/test/kotlin/org/happycode/karoo/lupinepiko/extension/` (`LupinePikoExtensionTest.kt`, `LupineGraphicalDataTypeTest.kt`, `LupineRemoteViewsRendererTest.kt`) for `Emitter`, `ViewEmitter`, and `ViewConfig` test patterns.
