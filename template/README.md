# Example Mod

A starting point for a Stein Loader mod for Minecraft 1.8.9.

With Gradle (Java 25 or newer):

```sh
./gradlew build         # -> build/libs/ExampleMod.steinmod   (Windows: gradlew build)
./gradlew installMod    # build and copy into .minecraft/mods
```

Or with the SDK alone (JDK 25):

```sh
java -jar stein-sdk.jar setup      # once
java -jar stein-sdk.jar build      # -> build/ExampleMod.steinmod
java -jar stein-sdk.jar install    # build and copy into .minecraft/mods
```

To use it in IntelliJ IDEA, open this folder and let it import the Gradle project.

What it shows:

- `ExampleMod` — the entry point: typed events registered in its constructor (`Events.on`), a key binding (O), an
  orange outline on the block you look at (the `BlockHighlight` draw description), a client-side `/example` command
  (`ChatSend`, cancelled) that reads a private game field directly, and options on the Panel.
- `FpsElement` — an element on the HUD grid (Right Shift to place it; new elements start turned off).
- `ExampleScreen` — a settings screen written like any `GuiScreen`, opened from the mod list's *Configure* button.
- `mixin/GuiIngameMixin` — a mixin that hides the crosshair while a screen is open, listed in
  `examplemod.mixins.json`. Write mixins with the same readable names: the build checks them and makes the refmap.

`./gradlew runClient` plays the game with your mod, using the Stein installed on this machine (debug the task from the
IDE to stop at breakpoints); `./gradlew genSources` decompiles the game so the IDE shows its code.

Rename the package, the `id` in `src/main/resources/steinmod.json`, the `assets/examplemod` folder, the mixin config
(and its `"package"`) and `rootProject.name` in `settings.gradle` to your own.
The full guide is in the SDK's `README.md`.

The template is MIT-licensed, like the SDK: start your mod from it under any licence you like.
