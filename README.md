This Android library offers a **standardized way** for app developers to

- **provide chess engines to other chess apps**

- **use provided chess engines in other chess apps**

The Stockfish example app now targets **ARM64 only**. The current engine binary
is injected by the Stockfish CI workflow from the ARM64 build artifact; this
repository intentionally does not ship prebuilt engine binaries.


# Engine authors: how to provide a chess engine using this library #

  * See the StockfishChessEngine directory for an example of an app which provides Stockfish to other apps. Its Gradle build uses the top-level ChessEngineSupportLibrary project directly, so there is no second library copy inside StockfishChessEngine.

# GUI authors: how to support the open exchange format #

  * Import the library. Android Studio: File - New - Import Module (select the chessEngineSupportLibrary directory)
  * use something like:
```java
EngineResolver resolver = new EngineResolver(context);
List<Engine> engines = resolver.resolveEngines();
```
> engines is now a list of ChessEngines for the current target. E.g.:
```java
TextView text = findViewById(R.id.exampleText);
for (ChessEngine engine : engines) {
    text.append(engine.getName() + ": " + engine.getEnginePath() + "\n");
}
```
> you can directly execute the engine from the engine path

# Licensing #

The wrapper/library source is Apache 2.0 (see LICENSE). The Stockfish binary
injected by CI is GPL-3.0; see NOTICE for the license split and source
provenance, and licenses/GPL-3.0.txt for the full license text.
