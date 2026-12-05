# Stein Loader — Mod Developer Guide

Stein Loader is a mod platform for the **Minecraft 1.8.9 client**, running on the Stein Bridge: Java 25, LWJGL 3 and a
faster renderer that does not change how the game looks. Mods are client-side and work on any vanilla server.

This guide covers everything you need to write, build and ship a mod.

> **The API is experimental.** It works and it is what our own mods use, but anything marked `@Experimental` may still
> change between Stein Loader versions. Tell us what you miss — this is the time to shape it.

**Download** `stein-mod-template.zip` (and `stein-sdk.jar` if you build without Gradle) from the
[latest release](https://github.com/Stein-Project/sdk/releases/latest). **Example:** [`examples/damage-indicator`](examples/damage-indicator) is a
complete mod — damage numbers over entities, a HUD element, a Panel page with a slider and a key picker, and a key that
turns the numbers on and off. **Licence:** the SDK, the API, the template and the examples are [MIT](LICENSE).

- [How it differs from Forge](#how-it-differs-from-forge)
- [Quick start with Gradle](#quick-start-with-gradle)
- [Running and debugging the game](#running-and-debugging-the-game)
- [Command line (no Gradle)](#command-line-no-gradle)
- [Project layout](#project-layout)
- [steinmod.json](#steinmodjson)
- [Game names and private members](#game-names-and-private-members)
- [Mixins](#mixins)
- [Events](#events)
- [Services](#services)
- [Rules of the road](#rules-of-the-road)
- [Troubleshooting](#troubleshooting)

## How it differs from Forge

| | Forge 1.8.9 | Stein Loader |
|---|---|---|
| Runs on | Java 8, LWJGL 2 | Java 25, LWJGL 3 |
| Side | client and server | client only (any vanilla server) |
| How mods change the game | event bus + coremods (ASM) | typed events and services, plus **Mixin** for anything else |
| Rendering | stock fixed-function OpenGL | Stein GFX on Vulkan or OpenGL 4.1+ core (the only renderer); draw through `Render`, `WorldRender` and `Mesh` |

Prefer the Loader's events and services: they are a stable contract, they cost nothing when nobody listens, and two
mods using the same event never fight. Where no event fits, write a [mixin](#mixins): the SDK checks every game name it
uses when you build and translates it for the game. Mixins depend on the game's code (and on what Stein replaced in
it), so they are not covered by the API's stability promise. Missing an event? Ask for it (see
[Troubleshooting](#troubleshooting)).

## Quick start with Gradle

You need **Java 25 or newer** and **Minecraft 1.8.9** installed. If you have never played 1.8.9, the
SDK downloads the game from Mojang, the same way the launcher does. Nothing else to install: the Gradle wrapper
downloads Gradle.

Your mod is **Java 25**, not the Java 8 of Forge mods: it compiles with `--release 25`, and records, sealed types,
pattern matching in `switch`, text blocks and `var` all work in game.

```sh
# 1. Start from the template (or copy examples/damage-indicator).
unzip stein-mod-template.zip -d my-mod && cd my-mod

# 2. Build: produces build/libs/ExampleMod.steinmod (the "name" without spaces).
./gradlew build            # Windows: gradlew build

# 3. Or build and copy into .minecraft/mods in one go.
./gradlew installMod
```

On Linux and macOS, run `chmod +x gradlew` once if the zip lost the executable bit.

The first build prepares the game for compiling (see [below](#command-line-no-gradle): the same `setup`, once per
machine, in `~/.stein-sdk`). Then start the game with the **Stein Loader** profile.

The project is an ordinary Gradle project using the plugin `dev.xavier.stein.mod`:

```groovy
// settings.gradle
pluginManagement {
    repositories {
        maven { url = uri("https://raw.githubusercontent.com/Stein-Project/sdk/maven") }
        gradlePluginPortal()
    }
}

// build.gradle
plugins {
    id 'dev.xavier.stein.mod' version '0.3.0'
}

stein {                                          // all optional
    sdkVersion = '0.3.0'                         // the stein-sdk.jar release to use (default: the plugin's version)
    minecraftDir = file('D:/Games/.minecraft')   // if your .minecraft is not in the usual place
    loaderApi = false                            // compile against the Loader core only (a mod made of mixins only)
    installDir = file('D:/Games/.steinclient')   // the Stein installation runClient starts (default: found for you)
    runDir = file('run')                         // runClient's game folder (default: build/run)
    modsDir = file('../more-mods')               // more .steinmod files for runClient
    runJvmArgs = ['-Xmx3G']                      // more JVM arguments for runClient
    runArgs = ['--server', 'localhost']          // more game arguments for runClient
}
```

The plugin downloads `stein-sdk.jar` from the SDK releases into the Gradle cache and uses it for everything
that involves the game: Gradle only compiles your code, and the SDK translates, checks and packs it — the `.steinmod`
is the same as the one `java -jar stein-sdk.jar build` makes.

| Task | What it does |
|---|---|
| `build` / `assemble` | compile, then `steinmod` |
| `steinmod` | translate the compiled classes to the game's names, check every reference to the game, pack `build/libs/<Name>.steinmod` |
| `installMod` | `steinmod`, then copy it into `<minecraftDir>/mods` |
| `steinSetup` | prepare the game for compiling; runs by itself the first time, skipped once done |
| `runClient` | build, then play the game with Stein and your mod (see [Running and debugging the game](#running-and-debugging-the-game)) |
| `debugClient` | `runClient` with a debugger port open on 5005 |
| `genSources` | decompile the game (readable names) so the IDE shows its code; local only |
| `genIntellijRuns` / `genEclipseRuns` | IDE run configurations for `runClient` and for attaching to `debugClient` |

The plain `jar` task is turned off: a jar with readable names does not run in the game.

**IDE.** Open the project folder in IntelliJ IDEA (or *File → Open* the `build.gradle`) and let it import it. The
game with readable names, the Loader API, Mixin and the game's libraries show up as compile-only libraries, including
the members your `access` opens. The first import takes a minute more: that is the one-time setup. Each jar in
`~/.stein-sdk/1.8.9` has its `-sources.jar` next to it, which the IDE picks up (if IntelliJ still offers *Choose
Sources…*, pick that file). For the game's own code, run `./gradlew genSources` once and reload the Gradle project.
Changed `access` in `steinmod.json`? Reload the Gradle project. Eclipse works the same with Buildship (apply the
`eclipse` plugin as well to get the sources attached).

Jars in `libs/` (the API of another mod, see [Talking to another mod](#talking-to-another-mod)) are added for compiling
too, as with the command line. The API is also published as `dev.xavier.stein:stein-api` in the same Maven repository,
for tools that want it; you do not need it with the plugin.

## Running and debugging the game

```sh
./gradlew runClient                        # build, then play with Stein and this mod
./gradlew runClient -Pstein.debug=true     # the same, with a debugger port on 5005
./gradlew debugClient                      # a debugger port on 5005 (-Pstein.debugSuspend=true waits for it)
./gradlew genIntellijRuns                  # IntelliJ IDEA run configurations (genEclipseRuns for Eclipse)
```

`runClient` starts **the Stein installed on your machine** — the one the Stein Client or the installer made, with the
game it adapted from your own copy — with a game folder of the project's (`build/run`: worlds, options, logs). Its
`mods` folder holds your mod and the `.steinmod` files of `modsDir` (or `-Pstein.mods=<folder>`), refreshed on every
run. Nothing from your installation is copied or changed. It looks in the Stein Client's folder first, then in your
`.minecraft`; `installDir` (or `-Pstein.installDir=<folder>`) points at another one. Install Stein and start the game
once before the first `runClient`.

From IntelliJ IDEA, run or **debug** the `runClient` task (Gradle tool window, or the configuration `genIntellijRuns`
writes): debugging it attaches the IDE's debugger to the game, with breakpoints in your code. Changing code needs a
new run (the game runs the built `.steinmod`, with the game's names, not the IDE's classes). Any other debugger can attach to `debugClient` on port 5005
(`-Pstein.debugPort` for another port).

More options: `runJvmArgs` / `-Pstein.jvmArgs="..."`, `runArgs` / `-Pstein.args="--server localhost --port 25565"`,
`username` (default `Dev`, offline).

## Command line (no Gradle)

The SDK is a single jar and works without Gradle. You need **JDK 25**.

```sh
# 1. Once: prepare the game for compiling (readable names, see below).
java -jar stein-sdk.jar setup

# 2. Start from the template.
unzip stein-mod-template.zip -d my-mod && cd my-mod

# 3. Build: produces build/ExampleMod.steinmod (the "name" without spaces)
java -jar stein-sdk.jar build

# 4. Or build and copy into .minecraft/mods in one go.
java -jar stein-sdk.jar install
```

Then start the game with the **Stein Loader** profile. Your mod shows up in the mod list (the Stein Loader tab on the
pause menu), with the reason if it did not load.

Also: `java -jar stein-sdk.jar sources` decompiles the game for reading (as `genSources`), and `build` and
`classpath` take `--core-only` (compile against the Loader core without the Loader API).

`setup` uses the Minecraft jar from your own installation (checked against Mojang's checksum) and downloads the MCP
mappings from the Forge maven. It builds the compile jars **on your machine**, in `~/.stein-sdk` (or
`STEIN_SDK_HOME`). Nothing from Mojang or MCP is shipped inside the SDK — and you must not ship it in your mod either.
Use `--mc <folder>` if your `.minecraft` is somewhere else.

### IDE

Run `java -jar stein-sdk.jar classpath .` in your project and add the listed jars as libraries of your project
(IntelliJ: *Project Structure → Libraries*; Eclipse: *Build Path → Add External JARs*). With the project folder given,
the game jar listed first is the one with your `access` members opened (in `build/stein`); without it, the shared one.
Each listed jar has its `-sources.jar` next to it (the game's after `sources`): attach it to get the documentation and
the code in the editor. Set the project SDK to Java 25. Build with the SDK command, not the IDE: the SDK also
translates the names back to the game's.

### Other build tools

`build` is two steps you can also run separately — compile against `classpath <project>` with `--release 25`, then:

```sh
java -jar stein-sdk.jar pack <classesDir> <resourcesDir> <out.steinmod>
```

`pack` translates the compiled classes to the game's names, checks every reference to the game and packs them with
the resources (which must include `steinmod.json`). That is what the Gradle plugin runs.

## Project layout

```
my-mod/
  src/main/java/...               your code
  src/main/resources/
    steinmod.json                 the manifest (required)
    pack.mcmeta                   if you have assets
    assets/<your-id>/...          textures, lang files, sounds
  libs/                           extra jars to compile against (optional)
  build.gradle, settings.gradle   Gradle (optional; gradlew and gradle/ come with them)
  build/libs/<Name>.steinmod      the output with Gradle (build/<Name>.steinmod with the command line)
```

A `.steinmod` is a jar with another extension (old Forge tries to load every `.jar` in the mods folder). Everything in
`src/main/resources` goes into it as is; `assets/` becomes a resource pack, like a Forge mod.

## steinmod.json

```json
{
  "id": "examplemod",
  "name": "Example Mod",
  "version": "1.0.0",
  "author": "You",
  "description": "Shown in the mod list.",
  "entry": "com.example.examplemod.ExampleMod",
  "loader": "0.1.14",
  "depends": {"othermod": "1.2.0"},
  "optional": {"steinhud": "0.1.11"},
  "access": ["net/minecraft/client/gui/GuiPlayerTabOverlay.drawPing"],
  "mixins": ["examplemod.mixins.json"],
  "priority": 1000
}
```

| Key | Required | Meaning |
|---|---|---|
| `id` | yes | Unique id: lowercase, no spaces. Other mods and the config use it. |
| `name`, `version`, `description` | | Shown in the mod list. `version` is compared as numbers (`1.10.0` > `1.9.0`). |
| `author` / `authors` | | A string, or a list of strings. |
| `entry` | yes | The class implementing `SteinMod` (or a list of them). Needs a public no-argument constructor. |
| `loader` | yes | The **minimum Stein Loader version** your mod needs. Use `0.1.14` or newer: the Loader adapts your mod to the engine when it loads it. |
| `depends` | | Mods you cannot run without, `{"id": "minimum version"}`. Without them your mod does not load, and the list says why. They load before you. |
| `optional` | | Mods you use when present. If present, they must be at least that version; they load before you. |
| `access` | | Protected game methods you call from outside their class hierarchy (see below). Compile-time only. |
| `announce` | | `false` keeps the mod out of the list the Loader sends to multiplayer servers (it still shows in the player's mod list). Default `true`. Loader 0.1.16+. |
| `features` | | What a server can turn off in your mod, a list of names. It goes in the list sent to the server, and your mod asks `Server.allows("name")` before using each one. |
| `source` | | The `https` address of your mod's index (`steinmods.json`). The player's Panel then says when a newer version is out. |
| `mixins` | | Your [mixin](#mixins) configs, files at the root of `src/main/resources`. Loader 0.2.0+. |
| `priority` | | Order among mods, default `1000`. Higher applies its mixins later (so it sees, and can override, what lower ones did); for events, lower runs first. Ties: dependencies first, then the id. Loader 0.2.0+. |

## What a server can turn off

A server can turn off a whole mod or a feature of it, on the `SteinLoader` plugin channel (format byte `1`, then a
length-prefixed string, the same as the list the Loader sends):

```json
{"disable":[{"mod":"steinminimap","feature":"minimap"},{"mod":"steincombat"}]}
```

Every packet is the complete list, so an empty one gives everything back; leaving the server does too. The Loader
answers with the list of mods again, with what is off in `disabled`. Nothing the player chose changes.

- **A feature**: your mod leaves it off, asking `Server.allows("name")`.
- **A whole mod**: the Loader stops your events and takes your HUD elements, your Panel page and your keys out of the
  game, whatever your mod does. `onSuspend` and `onResume` are for what it cannot see: threads of your own, something
  you set on the game. A key you hold with `hold(true)` is let go; hold it again in `onResume` if you want it back.

This rests on the client's word: it is a request, and a changed client can ignore it.

## Game names and private members

You write your mod with the **MCP stable_22** names — `Minecraft.getMinecraft()`, `mc.thePlayer`,
`GuiScreen.drawScreen` — the same names as Forge 1.8.9 mods and tutorials. The SDK translates them to the game's
obfuscated names when it builds, and checks that every game class, field and method you use exists. Overridden methods
(`initGui`, `drawScreen`, `actionPerformed` in your `GuiScreen`) are translated too.

**Private fields and methods are available directly.** The compile jar has them opened, so you write:

```java
int fps = Minecraft.debugFPS;                  // private static in the game
overlay.header                                  // private field of GuiPlayerTabOverlay
mc.session = new Session(...);                  // private *final* field — writing works too
```

In the game those members stay private; when your mod loads, the Loader links each access to the member once, and
the JIT treats it as a direct access. **Do not use reflection with names in strings** (`getDeclaredField("...")`):
strings are not translated, so it breaks in the real game.

Two limits:

- **Protected methods** stay protected in the compile jar, so you can override them as usual (`protected void
  keyTyped`). To *call* one from outside its hierarchy, list it in `access` as `"net/minecraft/…/Class.methodName"`,
  with the name you write in your code.
- **Constructors and non-public classes** cannot be opened: `new SomePrivateClass()` will not work.

## Mixins

A mixin adds code into a game class when it loads: at the start of a method, around a call, in place of a value. Stein
uses the [Mixin](https://github.com/SpongePowered/Mixin/wiki) library with
[MixinExtras](https://github.com/LlamaLad7/MixinExtras/wiki); their documentation applies as written. The template has
one: [`GuiIngameMixin`](template/src/main/java/com/example/examplemod/mixin/GuiIngameMixin.java) hides the crosshair while
a screen is open.

```java
@Mixin(GuiIngame.class)
public abstract class GuiIngameMixin {
    @Shadow @Final private Minecraft mc;

    @Inject(method = "showCrosshair", at = @At("HEAD"), cancellable = true)
    private void examplemod$hideWithScreenOpen(CallbackInfoReturnable<Boolean> cir) {
        if (mc.currentScreen != null) {
            cir.setReturnValue(false);
        }
    }
}
```

1. Put your mixins in **a package of their own** inside your mod's (`com.example.examplemod.mixin`): Mixin refuses to
   load any other class from it.
2. List them in a config at the root of `src/main/resources`, `<your-id>.mixins.json`:

   ```json
   {
     "required": true,
     "minVersion": "0.8",
     "package": "com.example.examplemod.mixin",
     "compatibilityLevel": "JAVA_25",
     "mixins": ["GuiIngameMixin"],
     "injectors": {"defaultRequire": 1}
   }
   ```
3. Name the config in `steinmod.json`: `"mixins": ["examplemod.mixins.json"]`, and set `"loader"` to `0.2.0` or newer.

**Names: write the readable ones, the refmap is automatic.** Use the same MCP names as the rest of your code, in class
literals and in strings alike (`method = "showCrosshair"`, `target = "Lnet/minecraft/client/Minecraft;getRenderViewEntity()Lnet/minecraft/entity/Entity;"`).
When it builds, the SDK translates them to the game's obfuscated names: `@Shadow` and `@Overwrite` members are renamed
in your class like the rest of your code, and the strings in annotations (injector `method`s, `@At` targets, accessor
and invoker names, `@Mixin(targets = ...)`) go into a refmap, `<your-id>.refmap.json`, which the SDK writes and sets
as `"refmap"` in each config. Do not write a refmap yourself.

**Checked at build time.** Every game name a mixin uses must exist, or the build stops with the name as you wrote it:

```
com.example.examplemod.mixin.GuiIngameMixin: @Inject method "showCrosshairs": net.minecraft.client.gui.GuiIngame has no method showCrosshairs (did you mean showCrosshair()Z?)
```

- **Overloads:** a method name with more than one overload needs its descriptor: `method = "drawString(Ljava/lang/String;III)I"`.
- **Patterns** (regular-expression selectors, `@Desc`) are not translated; the build warns. Write the name instead.
- **Stein's own classes** (`dev.xavier.stein.*`) cannot be mixin targets: they change with every version. What Stein
  does is reached through the Loader's events and services.
- **One mixin, one target** when it has `@Shadow` or `@Overwrite` members (their game names differ per class).
- The Loader API is optional for a mod made only of mixins: `stein { loaderApi = false }` compiles against the Loader
  core alone. Players always have both.

**Targets Stein rewrote.** Stein adapts some of the game when it installs: method bodies it replaced, calls it
redirected, and the drawing that Stein GFX does itself. A mixin aimed at one of those would find nothing to change, so
the Loader stops the mod at startup with a message naming the target and what to use instead (an event, or a
declarative description for drawing): *"this method is drawn by Stein GFX: use …"*. The list ships with each Stein
Bridge version, which also says in its changelog when a target joins it. A mixin that throws while the game runs
suspends only its own mod, and the mod list says why.

**Priority.** Two mods injecting at the same place run in `priority` order (from `steinmod.json`); conflicting
`@Overwrite`s and `@Redirect`s are reported by Mixin, and the Loader shows which mods conflict.

**Rules.** Mixins follow the same rules as the rest of your mod: draw only through the Stein API (no direct OpenGL), and
keep the hot paths cheap — a handler in a per-frame method runs every frame. Prefix your handlers and added members with
your mod id (`examplemod$...`): they become members of the game class, next to other mods'.

## Events

Listen to typed events with `dev.xavier.stein.loader.api.event.Events` (Loader API 0.2.0, `@Experimental`): one class
per point in the game, with the game's own types (MCP names) and a fixed contract written in the class
(`@EventContract`): when it fires (`PRE`, `POST`, or `AT` a value the game asks for), what a listener may do (observe,
modify, replace, cancel, draw), on which thread, and how listeners are chained:

- `ALL`: everyone hears it, even after one cancels (notices: `EntityHurt`, `ClientTick.End`);
- `CHAIN`: each listener gets the value the one before it left; a cancel ends the chain (`FovCompute`, `ChatReceived`);
- `FIRST_WINS`: the first listener that cancels ends it (`AttackEntity`, `ScreenKey.Pre`).

```java
public final class MyMod implements SteinMod {

    public MyMod() {
        // a zoom: the field of view of every frame, a quarter while the key is held
        Events.on(FovCompute.class, e -> {
            if (zoomKey.isDown()) {
                e.fov(e.fov() / 4.0F);
            }
        });
        // drop the server's adverts before they reach the chat
        Events.on(ChatReceived.class, e -> {
            if (e.message().getUnformattedText().startsWith("[AD]")) {
                e.cancel();
            }
        });
        // a line under every item's tooltip, and a mark over the hotbar wherever the HUD grid put it
        Events.on(Tooltip.class, e -> e.lines().add("§7" + e.stack().getItem().getUnlocalizedName()));
        Events.on(HudElementDraw.Post.class, e -> {
            if (e.element() == HudElementDraw.Element.HOTBAR) {
                Render.rect(e.x(), e.y() - 2, e.width(), 1, 0x80FFFFFF);
            }
        });
    }
}
```

- **Order.** Lower priority runs first. `Events.on(type, listener)` takes your mod's `"priority"` (steinmod.json,
  default 1000); `Events.on(type, priority, listener)` sets one for that listener. Equal priorities run in mod id
  order, then in registration order. The Lens (the Bridge's visual options) listens at `Events.LENS_PRIORITY` (0).
- **Ownership.** A listener belongs to the mod that registered it: from your mod's constructor, its callbacks or its
  own listeners, it is yours. When your mod is turned off — by the player, by a server, or because one of its mixins
  failed — its listeners stop (and start again when it is back on), and their time counts for your mod in F3 and in the
  Profiler. A constructor that throws leaves nothing registered behind. Drawing descriptions are owned the same way
  (see Drawing).
- **Removing.** `Events.on` returns a `Subscription`; `remove()` takes the listener back from the next firing.
- **Cost.** A point nobody listens to costs nothing. The event object is reused for every firing: keep it only for
  the call, and do not allocate in the per-frame and per-entity ones (`FovCompute`, `NameLabelText`, `ChatRowDraw`).
- **Threads.** Almost every event fires on the game thread. `PacketIn` fires on the network thread and
  `BlockModelSelect` on the chunk build threads (several at once): see their contracts.

Where Stein GFX draws on its own fast paths (players, mobs, name labels, particles, the sky, the block highlight)
there is no "draw before/after" event: describe the look instead (`EntityAppearance`, `NameLabelStyle`,
`NameLabelDecor`, `ItemAppearance`, `FogParams`, `SkyColor`, `BlockHighlight`, `WorldDraw` layers; see Drawing).

| Area | Events |
|---|---|
| Life cycle | `GameStarting`, `GameStarted`, `GameStopping`, `ClientTick.Start/End`, `FrameStart`, `FrameEnd`, `ResourcesReloaded`, `AtlasStitch`, `WorldChanged`, `ChunkLoaded`, `ChunkUnloaded`, `EntityAdded`, `EntityRemoved` |
| Input | `KeyInput.Pre/Post`, `MouseInput.Pre/Post`, `MouseWheel`, `MouseLook`, `MovementInput`, `HotbarSelect` |
| Screens | `ScreenOpen`, `ScreenInit.Pre/Post`, `ScreenDraw.Pre/Post`, `ScreenKey.Pre/Post`, `ScreenMouse.Pre/Post`, `ScreenAction.Pre/Post`, `ScreenBackground.Pre/Post`, `Tooltip`, `TooltipDraw.Pre/Post`, `DebugText`, `MainMenuBranding` |
| HUD | `HudDraw.UnderGrid/Top`, `HudElementDraw.Pre/Post` (each of the game's HUD elements, with its box in the HUD grid), `PlayerListDraw`, `PlayerListName` |
| Chat | `ChatReceived` (types 0, 1 and 2), `TitleReceived`, `ChatLineAdded`, `ChatRowDraw`, `ChatClick`, `ChatSend` |
| Camera | `FovCompute`, `FovFactor`, `CameraSetup`, `HurtCamera`, `ViewBobbing`, `HandDraw` |
| World | `ItemModelSelect`, `BlockModelSelect`, `ArmorTexture`, `ParticleSpawn`, `SoundPlay` |
| Entities | `NameLabelText`, `GameHitboxDraw`, `EntityHurt`, `EntityDeath`, `HealthChanged` |
| Network | `ServerConnecting`, `ServerJoined`, `ServerLeft`, `PluginMessage.In/Out`, `PacketIn`, `PacketOut` |
| Player actions | `AttackEntity`, `InteractEntity`, `InteractBlock`, `UseItem`, `WindowClick`, `SlotChanged`, `WindowItems`, `LivingUpdate.Pre/Post`, `PlayerMove`, `SprintChange`, `MissPenalty`, `HitSlowdown` |

The Javadoc of each class (in `stein-api-sources.jar`) has its contract: when it fires, on which thread, what you
can change and what a cancel does.

### Migrating from 0.1.x

Loader API 0.2.0 removed the `on...` callbacks of `SteinMod`; register listeners from your mod's constructor instead.
`onPage`, `configScreen`, `onSuspend` and `onResume` stay: they are services, not events.

| 0.1.x callback | 0.2.0 |
|---|---|
| `beforeStartGame` / `afterStartGame` | `GameStarting` / `GameStarted` |
| `onTickEnd` | `ClientTick.End` (and the new `ClientTick.Start`) |
| `onKeyInput` / `onMouseInput` | `KeyInput.Post` / `MouseInput.Post` (with the key / button) |
| `onOverlay` / `onOverlayTop` | `HudDraw.UnderGrid` / `HudDraw.Top` |
| `beforeDrawScreen` / `afterDrawScreen` | `ScreenDraw.Pre` / `ScreenDraw.Post` |
| `onGuiMouseInput` | `ScreenMouse.Pre` (`cancel()` = the old `true`) |
| `onGuiKey` | `ScreenKey.Pre` |
| `onGuiInit` / `onGuiAction` | `ScreenInit.Post` / `ScreenAction.Pre` |
| `onChat` | `ChatReceived` (also type 2, the action bar; `cancel()` = the old `null`) |
| `onChatLine` / `onChatRowDrawn` / `onChatClick` | `ChatLineAdded` / `ChatRowDraw` / `ChatClick` |
| `onSendChat` | `ChatSend` |
| `onJoinGame` / `onDisconnected` | `ServerJoined` / `ServerLeft` |
| `onShutdown` | `GameStopping` |
| `onFov` / `onFovModifier` | `FovCompute` / `FovFactor` |
| `onTextureStitch` / `onModelsReloaded` | `AtlasStitch` / `ResourcesReloaded` |
| `onItemModel` / `onArmorTexture` / `onBlockModel` | `ItemModelSelect` / `ArmorTexture` / `BlockModelSelect` |
| `onAttackEntity` / `onInteractEntity` / `onWindowClick` | `AttackEntity` / `InteractEntity` / `WindowClick` |
| `onSlotChanged` / `onWindowItems` | `SlotChanged` / `WindowItems` |
| `onEntityHurt` / `onEntityDeath` / `onHealthChanged` | `EntityHurt` / `EntityDeath` / `HealthChanged` |
| `onHideEntity` / `onGhostEntity` / `onEntityColor` | `EntityAppearance` (`hidden()` / `ghost(alpha)` / `tint(argb)`) |
| `onHideGameHitbox` | `GameHitboxDraw` (cancel) or `EntityAppearance.hide(GAME_HITBOX)` |
| `onPlayerList` / `onPlayerListName` | `PlayerListDraw` / `PlayerListName` |
| `onNametag` | `NameLabelText` |
| `onRenderWorld` | `WorldDraw.register(Layer.AFTER_TRANSLUCENT, partialTicks -> ...)` |
| `onCustomPayload` | `PluginMessage.In` |
| `onPlaySound` | `SoundPlay` |
| `onRelationsChanged` | `Relations.onChange(listener)` (`Relations` is a helper now) |

Keys go in `GameStarted` as before (the game reads its options inside start-up). A callback that returned a value
(`true` to cancel, `null` to drop, a replacement) becomes `e.cancel()` or the event's setter.

## Services

| Class | What for |
|---|---|
| `Keys.bind(name, key, category)` | a key of your mod in the Controls screen, keeping the player's choice; `consumeClick()`, `isDown()`, `hold(true)` (e.g. a sneak toggle with `Keys.game(GameKey.SNEAK)`). Also the raw keyboard and mouse: `isDown(key)`, `isShiftDown()`, `isMouseDown(b)`, `click(b)`; the button and wheel of a mouse event come with the `MouseInput` and `ScreenMouse` events |
| `Hud.register(element)` | a `HudElement` on the HUD grid: the player moves, scales and toggles it; you size and draw it |
| `Page`, `Option` | your options on the Panel (`onPage`): toggles, cycles, colours, actions, lists, screens, sliders (`Option.slider`), key pickers (`Option.key`; `Option.keyRow` for a row that is all key, as in a list of key bindings). They are declarations: the Panel reads and drives them (a colour option stores a game colour code; `Colors.rgb(code)` turns it into a colour). `Option.action(label, () -> text, run)` shows a right-hand text read on every draw (a countdown, "Running...", the last result) |
| `Panel.open(parent, page)` | open the Panel on your page, e.g. from a button |
| `Net.sendPayload(channel, bytes)` | a plugin message to the server |
| `Net.set(proxy)` | route the connection (proxies) |
| `Mods.isLoaded(id)`, `Mods.version(id)` | other mods |
| `Mods.isActive(id)`, `Mods.caller()` | whether a mod runs now (not turned off by the player, a server or a failed mixin; no allocation, fine every tick), and which mod is calling your code (walks the stack: call it when a mod asks for something, not every frame). For shared code that keeps something per mod: remember `caller()` with the request and ignore it while `isActive` is false |
| `Inventory` | read the player inventory and the open window; real clicks (`pickup`, `quickMove`, `swapHotbar`, `drop`, raw `click`), open or closed inventory; slot rules (`accepts`, `isCraftingSlot`); close a container, resync — see below |
| `Targeting` | what the game aims at (`pointedEntity`), its reach, and the game's own `attack`, `swing` and `interact` |
| `Entities` | health, max health, absorption, armour and hurt time of any entity; `self()` is you; the players in the world (`players`, `player(nick)`), `name`, `distance`, `isInvisible`; every loaded entity (`all`), its `kind` (player, hostile, passive), `typeName`, and its position and yaw for the frame being drawn (`x`, `y`, `z`, `yaw` with `partialTicks`) |
| `Stacks` | item stacks: `create("diamond_sword", 1, damage)` for previews, `id`, `is(stack, "bow")`, `name`, `count`, `damage` / `maxDamage`, `sameKind`; `InventoryHelpers.count(s -> Stacks.is(s, "arrow"))` sums the inventory |
| `Effects` | active potion effects as API values (`Effects.of(entity)`) and their translated `name` with the level (`EffectHelpers.durationText` writes the time left) |
| `Terrain` | the loaded world for maps and radars: `height`, `isAir` / `isSolid` / `isWater`, `skyLight`, `hasSky`, and `color(x, y, z)` — the block as a detailed minimap paints it (texture average with the biome tint) — or the game's `mapColor` |
| `ModContext.of(this)` | your mod's id, version, `log()`, `folder()`, `config(Type.class)` and `secrets()` — like Spigot's `JavaPlugin` |
| `ModConfig<T>` | settings in `config/<id>.json`: field-by-field load (a bad value falls back to its default only), atomic save, `saveSoon()` |
| `Secrets` | passwords and tokens outside the JSON; on Windows protected by the system (DPAPI) |
| `Log.of(id)` | `[id] message` in the game log; `debug` with `-Dstein.debug=<id>` |
| `Tasks`, `Http` | work off the game thread and back on it (`async`, `later`, `onGameThread`); `Http.getText` |
| `Players` | the Tab list, teams, ping; `Players.list()` reads the whole Tab list in one pass (use it instead of asking nick by nick when drawing a list), plus the Tab `header`/`footer` and the list score. Groups and relations are helpers — see below |
| `Render`, `WorldRender`, `Mesh`, `Blend` | 2D and 3D drawing without touching OpenGL — see Render and Drawing below; also polygon fans, repeating textures (`texture(w, h, true)` + `drawFan`), items with your own count, effect icons, the Tab ping bars, player heads with the original skin on offline servers, text wrapping (`wrap`, `trim`) and the GUI size |
| `Server`, `Account` | the current server (normalised address, `connect`, `connectingAddress`, and whether it allows a feature: `allows("name")`, `restrictedBy`: the server decides, see below) |
| `Lang.tr(key, args)` | your `assets/<id>/lang/*.lang` in the player's language (English as fallback); also `ctx.tr(...)` |
| `Chat` | a line in the chat only for the player (`print`), the action bar, sending as the player (`send`, goes through `ChatSend`); the Stein chat's own message store (the game's is replaced, so a mixin into GuiNewChat does not reach it): read, remove, highlight, filter, limit, the message under the mouse, the input field. Making and reading text components: `ChatText` |
| `Screens` | which screen is open (`kind`: menu, multiplayer, disconnected, inventory, container…), its size, and the game's buttons (`button`, `buttonId`, `setLabel`) for `ScreenInit` / `ScreenAction` |
| `Game.fps()`, `fpsLimit()`, `refreshRate()` | the F3 FPS, the frame limit and the monitor refresh rate |
| `Game.partialTicks()`, `Game.itemData(stack)`, … | small helpers — see the Javadoc |

Everything added in Loader library **0.1.16** (players get it with Stein Loader 0.1.23) is `@Experimental`: a mod using it
sets `"loader": "0.1.16"`.

### Helpers

`dev.xavier.stein.loader.api.helpers` (in the same Loader API jar, `@Experimental(since = "0.2.0")`) holds what many
mods write on top of the API. The module is compiled **only against the public API and the game** — the build gives it
nothing else — so every helper is something your own mod could write with events, descriptions and mixins; read their
sources (`stein-loader-api-named-sources.jar`) as examples. A helper that needs an event registers its listener the first
time you use it, so an unused helper costs nothing. They are shared by every mod (one `Gameplay`, one click queue, one
`Relations`) and belong to none: turning a mod off does not stop a helper for the others. Each helper remembers which
mod asked for what (`Mods.caller()`) and ignores the requests of a mod while it is off (`Mods.isActive(id)`) — the same
two calls your own shared library can use.

| Helper | What for |
|---|---|
| `Gameplay` | switches that change how the game plays: sprint in all directions, no hit delay, sprint through the hit, no hit slowdown, no double-tap sprint, `stopSprinting`. Built on `MissPenalty`, `HitSlowdown` and `PlayerMove`. Servers detect them: say so to the player and start them off |
| `ClickQueue` | inventory clicks spread over the ticks (one per tick, owners taking turns, dropped if the window changes) |
| `VirtualContainer` | `openNext(ms)`: the next container the server opens stays open without a screen; `hideScreen()` |
| `InventoryHelpers` | `count`, `find`, `firstEmpty`, `room`, `stacksWith`, `armorPiece`, `armorValue`, `move`, `equip`, `unequip` |
| `Relations`, `Relation`, `PlayerGroups` | allies and enemies for every mod (see Relations); a player's group; `isValidNick` |
| `Raycast` | every entity on the line of aim, with options (see Targeting) |
| `ChatText` | text components: `text`, `plain`, `formatted`, `append`, `toJson` / `fromJson`, `clickAction` / `clickValue` |
| `Colors` | `alpha`, `mix`, and the game's colour codes: `rgb(code)`, `fmt(code)`, `colorName(code)`, `CODES` |
| `EffectHelpers`, `ScreenHelpers`, `TerrainHelpers`, `WorldRenderHelpers` | `durationText`, `findButton` (in `ScreenInit.Post`'s buttons), `forEachSpawner`, `entityBox` / `entityOutline` |

### Your mod's context

```java
public final class MyMod implements SteinMod {
    static final class Config { boolean enabled = true; String color = "c"; }

    private final ModContext ctx = ModContext.of(this);
    private final ModConfig<Config> config = ctx.config(Config.class);   // config/mymod.json

    public MyMod() {
        Events.on(GameStarted.class, e -> ctx.log().info("enabled: " + config.get().enabled));
        // or config.saveSoon() on every change; GameStopping catches the last second
        Events.on(GameStopping.class, e -> config.save());
    }
}
```

### Relations

One place, shared by all mods, for who is who (a helper: `dev.xavier.stein.loader.api.helpers.Relations`). It holds
data and notices only: nothing here protects, hides or paints anyone — that is up to whoever asks.

- **Ask:** `Relations.of(nick or entity)` → `SELF`, `GROUP` (your own group), `ALLY`, `ENEMY`, `NEUTRAL` or `NONE`
  (nobody says anything). `Relations.color(relation)` is the colour the player chose for it.
- **Say:** `Relations.setPlayer(source, nick, relation)`, `setGroup(source, name, relation)` — `source` is usually your
  mod id, so `clear(source)` removes only what is yours. A group is any name (clan, team, guild).
- **Decide by yourself:** `Relations.register(source, (nick, group) -> relation or null)`. `PlayerGroups.groupResolver(source,
  nick -> group, "" for none, or null)` tells what group a player is in on a server with its own convention;
  `PlayerGroups.group(nick)` is the group (by default the bracketed tag of the team prefix or the Tab name).
- `Relations.onChange(listener)` runs at the end of a tick in which anything changed.

A mod that marks allies and enemies (lists, clans, URL feeds and colours) is a provider; the HUD only asks.

### Render

```java
Render.roundRect(x, y, 120, 20, 4, 0xC0202020);
Render.text("Hello", x + 6, y + 6, 0xFFFFFFFF, true);
Render.item(Inventory.heldItem(), x + 100, y + 2, true);
Render.Texture map = Render.texture(128, 128);    // your own pixels: map.set(...), map.draw(...), map.release()
```

Shapes, text, images from resources, items, player heads, push/translate/scale/rotate, clipping and textures made by the
mod. The Stein renderer will change underneath (towards Vulkan); code drawing through `Render` keeps working, code calling
OpenGL, `GlStateManager` or `Tessellator` directly will not.

### Drawing

> The drawing API below (lines, outlines, gradients, arcs, meshes, blend modes and all of `WorldRender`) is new in the
> Loader library **0.1.24** and still `@Experimental`: a mod using it sets `"loader": "0.1.24"`.

**2D, in `Render`** (HUD elements, `HudDraw`, screens). Besides shapes, text, items and textures, it draws
`Render.line` and `Render.polyline` (thick lines, a chart or a path), `Render.rectOutline`, `Render.gradient`
(vertical or horizontal), `Render.arc` (cooldowns, progress rings), `Render.mesh` and `Render.blend(Blend, () -> ...)`.
`Render.Texture.smooth` picks linear instead of nearest filtering. Colors are ARGB; `Colors.alpha(argb, 0.5f)` scales the
alpha and `Colors.mix` blends two.

**3D, in `WorldRender`**, called from a `WorldDraw` layer (`WorldDraw.register(Layer.AFTER_TRANSLUCENT, pt -> ...)`;
`AFTER_TRANSLUCENT` is after water and glass, where most overlays go). You give **world coordinates** (the Loader handles the
camera; `WorldRender.cameraX/Y/Z` and `distance` are there if you need them, the drawer gets `partialTicks`) and **sizes
in blocks**. `push(x, y, z)` / `rotate` / `scale` / `pop` open a local space, so a shape can be built around its own
origin. `blockOutline` and `boxOutline` draw edges; `box`, `block`, `quad`, `triangle`, `circle`, `ring` and `beam` draw
solids; `entityBounds` gives an entity's box where it is drawn this frame (`WorldRenderHelpers.entityOutline` and
`entityBox` draw it); `label` (text) and `image` (an icon) always face the camera. Normally things hide behind blocks;
wrap the call in `WorldRender.throughWalls(() -> ...)` for markers that must never hide.

```java
// The block you look at, outlined through walls, with a label over it.
WorldDraw.register(WorldDraw.Layer.AFTER_TRANSLUCENT, pt -> WorldRender.throughWalls(() -> {
    WorldRender.blockOutline(x, y, z, 0.02, 0xFF55FFFF);
    WorldRender.label("Chest", x + 0.5, y + 1.4, z + 0.5, 1, 0xFFFFFFFF);
}));
```

**`Mesh`**: geometry built once and drawn many times, in 2D (`Render.mesh`) or 3D (`WorldRender.mesh`), at any
transform. Primitives: `LINES`, `LINE_STRIP`, `TRIANGLES`, `TRIANGLE_STRIP`, `TRIANGLE_FAN`, `QUADS`. Formats: `COLOR`,
`TEXTURE`, `TEXTURE_COLOR`. Build it outside the drawing events (when the mod starts, or when its content changes), never
every frame, and call `release()` when you are done with it.

```java
Mesh arrow = Mesh.builder(Mesh.Primitive.TRIANGLES, Mesh.Format.COLOR)
        .vertex(0, 1, 0).color(0xFFFF5555)
        .vertex(-0.5, 0, 0).color(0xFFFF5555)
        .vertex(0.5, 0, 0).color(0xFFFF5555)
        .build();
// later, in a WorldDraw layer: WorldRender.mesh(arrow, x, y, z);
```

**`Blend`** modes, for `Render.blend` and `WorldRender.blend`: `NORMAL`, `ADDITIVE` (glows, beams), `MULTIPLY`
(darken), `SCREEN` (lighten softly).

**Ownership.** Every description you register (`WorldDraw` layers, `EntityAppearance`,
`NameLabelDecor`, `ItemAppearance`, `FogParams`, `SkyColor`, `BlockHighlight`, `BlockModelRule`) belongs to your mod,
like a listener: while your mod is off it stops applying and drawing — nothing to unregister in `onSuspend` — and the
time it takes counts for your mod in F3 and in the Profiler. `Registration.remove()` takes it back for good.

**Not supported:** custom shaders, stencil, points, GL line width (use `Render.line` or `Render.polyline`), your own display
lists or VBOs, and direct OpenGL, `GlStateManager` or `Tessellator` calls — under Stein GFX they may draw nothing.

### Inventory

`Inventory`, `Targeting`, `Entities` and the events next to them are new in the Loader library **0.1.15** (players get it with Stein Loader 0.1.22) and still `@Experimental`: a mod using them sets `"loader": "0.1.15"`.

Two ways to point at a place. A **slot** is the slot number in the *current window* — the open chest, furnace or
crafting table, or, with none open, the player's own inventory (window 0, which exists even with the inventory
closed); it is what the game's click uses, and it changes from window to window. An **inventory index** is the fixed
position in the player's inventory: 0-8 hotbar, 9-35 main, 36-39 armour (36 boots … 39 helmet). `slotOf(index)` and
`inventoryIndexOf(slot)` translate.

Reading is free. Every action (`pickup`, `quickMove`, `click`, and the helpers' `InventoryHelpers.move` / `equip` /
`unequip`, `ClickQueue`…) is a real click (`PlayerControllerMP.windowClick`): the
server gets the same packet a player's click sends. Keep actions for what the player asked for, one at a time — a
button, a key — and not for automating play: many servers forbid that, and they watch click speed.

```java
// How many arrows you carry, next to the bow on the HUD (a HudElement's layout/draw).
int arrows = InventoryHelpers.count(s -> Stacks.is(s, "arrow"));
Render.item(Stacks.create("arrow", 1, 0), 0, 0, false, String.valueOf(arrows));
```

### Targeting

`Targeting.pointedEntity()` is what the game is aiming at. The helper `Raycast.of()` lists every entity on the crosshair
line within attack reach (3 blocks, 6 in creative), nearest first, and `Ray.blockDistance` is where the line hits a
block (with `blockId` and `blockX/Y/Z`: which block, and where). For looking farther, `Raycast.of(query)` takes options:
a reach, `living()` for living entities only, a bigger `margin` around each entity (easier to point at something far
away), blocks the line goes through (`passThrough(Raycast.FOLIAGE)`, `Raycast.GLASS`, or your own ids), and
`cutAtBlock()`.

```java
// "What am I looking at": name and health of the living thing on the crosshair, up to 32 blocks, seeing through leaves.
Raycast.Hit hit = Raycast.of(Raycast.query()
        .reach(32).living().margin(0.3).passThrough(Raycast.FOLIAGE)).first();
if (hit != null) {
    String line = Entities.displayName(hit.entity) + " §c" + Math.round(Entities.health(hit.entity)) + " ❤";
    Render.text(line, 0, 0, 0xFFFFFFFF, true);
}
```

### Damage

`EntityHurt` fires when anyone you can see takes a hit — it is the server's "hurt" signal, the one behind the red
flash — and `HealthChanged` tells how much, from the health the server syncs (yours always; others' only if the
server sends it — many servers send full health for everyone). `Entities` reads health, absorption and armour.

```java
// Damage indicator: remember each hit, draw it over the entity for a second (in a WorldDraw layer).
Events.on(HealthChanged.class, e -> {
    float damage = (e.oldHealth() + e.oldAbsorption()) - (e.newHealth() + e.newAbsorption());
    if (damage > 0) {
        hits.add(new Hit(e.entity(), damage, System.currentTimeMillis()));
    }
});
```

### Talking to another mod

All mods share one class loader. Declare the other mod in `depends` (or `optional`), put a jar of its API classes in
your `libs/` (built with readable names, like your own code — only for compiling, it is not copied into your mod),
and call it directly. With `optional`, check `Mods.isLoaded("theirid")` before touching any of its
classes: a class is only looked up when the code using it runs.

## Publishing your mod

Players can put your `.steinmod` in their mods folder by hand, but then it never updates. To have the Stein Client
install and update it, publish a **mod index**, `steinmods.json`, with every stable release, always at the same link:

```text
https://github.com/<you>/<repo>/releases/latest/download/steinmods.json
```

The player pastes that link (or the JSON itself) under third-party mods in the Stein Client, reads a security
warning that names you and where the files come from, and from then on the client downloads each new version you
release. One index can list one mod or several.

```json
{
  "format": 1,
  "name": "My mods",
  "author": "You",
  "homepage": "https://github.com/you/my-mod",
  "source": "https://github.com/you/my-mod/releases/latest/download/steinmods.json",
  "mods": [
    {
      "id": "mymod",
      "modId": "mymod",
      "name": "My Mod",
      "version": "1.0.0",
      "file": "MyMod.steinmod",
      "url": "https://github.com/you/my-mod/releases/download/v1.0.0/MyMod.steinmod",
      "sha256": "<sha256 of the file, 64 hex digits>",
      "loader": "0.1.25",
      "description": "One line for the mod list."
    }
  ]
}
```

- `modId` is the `id` of your `steinmod.json`: the client refuses a download whose id is not the one the index says.
- `file` is a plain file name ending in `.steinmod`; `url` must be `https`; `sha256` is checked before the file
  enters the mods folder.
- `loader` is the oldest Stein Loader your mod runs on, as in `steinmod.json`.
- `source` is the link of the index itself: it is what a player who pastes the JSON ends up following.
- An official mod with the same `modId` always wins over a third-party one.

The official mods do all of this in their release workflow (for example
[HUD](https://github.com/Stein-Project/hud): `.github/workflows/release.yml` and
`.github/scripts/mod.sh`): push a `v<version>` tag and they build the mod, check the changelog and publish the
release with its `steinmods.json`. Copy them and change the mod's id and description at the top of the workflow.

## Rules of the road

- **Stay fast.** Some events run for every entity or item every frame (`EntityAppearance`, `ItemModelSelect`, `NameLabelText`, …): answer
  quickly and do not allocate there. `BlockModelSelect` runs on the chunk-building threads, several at once: no shared
  mutable state without care, and no OpenGL. The F3 screen shows what each mod costs per frame ("Mod time"), counting
  its per-frame events and its HUD elements — keep yours low.
- **Draw through `Render`, `WorldRender` and `Mesh`**; direct OpenGL, `GlStateManager` and `Tessellator` calls are not
  supported. Stein GFX, the only renderer, runs the game on Vulkan or in an OpenGL 4.1 core context: a mod that calls
  old, fixed-function OpenGL (`glBegin`/`glVertex`, display lists) is left out of the game, with the reason in the mod
  list, and `GlStateManager` or `Tessellator` drawing may show nothing.
- **Save your settings** with `ModContext.of(this).config(Settings.class)`: it lands in `config/<your-id>.json` and survives a bad value.
- **Be honest with servers.** Most servers forbid anything that plays for the player or gives a combat advantage (automated clicks, extended reach, hitting through others). Build things that show information or make the game nicer to use. The Loader tells the server which mods are loaded.

## Troubleshooting

- **"reference(s) to the game that do not exist"** at build: a name that is not in 1.8.9, or a typo. The message
  names the class and member.
- **"problem(s) in the mixins"** at build: a mixin names a game member that does not exist (with the closest names),
  a method with overloads without its descriptor, or one of Stein's own classes. **"problem(s) with the mixin
  configs"**: a config that is missing, outside your mod's package, or listing a class that is not a mixin.
- **A mixin target "rewritten by Stein"** when the game starts: the mixin aims at a method Stein replaced or draws
  itself; the message says what to use instead (see [Mixins](#mixins)).
- **`runClient` finds no Stein installation:** install Stein (Stein Client or installer), start the game once, or set
  `installDir`.
- **Mod greyed out in the list:** the reason is next to it — missing dependency, Loader too old, broken manifest, old
  OpenGL calls with Stein GFX.
- **Mod failed to load:** the reason is in the list, the stack trace in `logs/latest.log`.
- **Missing an event?** Tell us where in the game you need to hook in and what the Forge equivalent is. Events are how
  the Loader grows.

## Building the SDK

The SDK packs the Stein Loader jars mods compile against (`loaderJars` in `gradle.properties`), Mixin and MixinExtras.
A clone of this repository builds on its own: it downloads the released Loader jars (`steinApiVersion`) from the Maven
repository, or takes them from a Loader build next to it (`../loader`, or `-PloaderDir=`). Then:

```sh
./gradlew build            # build/sdk/stein-sdk.jar and build/sdk/stein-mod-template.zip
./gradlew templateTest     # the template, the examples, test/apitest and test/mixintest built with the new jar
                           # (command line); the refmap checked name by name; test/mixinerrors must fail
./gradlew pluginTest       # the template built by its own Gradle wrapper with the plugin from build/maven-repo,
                           # runClient against a made-up installation, the IDE run configurations
./gradlew publishPlugin    # the Gradle plugin and stein-api into build/maven-repo (-PsteinRepo=<folder>)
```

You need a JDK 25 or newer (`JAVA_HOME`); Gradle finds or downloads the JDK 25 it runs and compiles with. The first `templateTest` downloads Minecraft 1.8.9 from Mojang and the MCP mappings into `build/sdk-home`.
[`test/apitest`](test/apitest) is an in-game test of the whole API (see its README).

## Development

The development guide is [CONTRIBUTING.md](CONTRIBUTING.md).

## Licence

The Stein SDK, the Stein Loader API, the template and the examples are licensed under the [MIT License](LICENSE).
Third-party notices are in [NOTICE](NOTICE). The Stein name and logo are not covered by the licence: see the
[trademark policy](https://github.com/Stein-Project/.github/blob/main/TRADEMARK.md).

Stein is not an official Minecraft product. It is not approved by or associated with Mojang or Microsoft.

Created by [Breno Xavier](https://github.com/brenoxavier).
