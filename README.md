# Macro Recorder

A Minecraft mod that **copies what you do and does it again for you**.
Record yourself building, mining or farming, then press one key and the mod repeats it,
once, ten times, or forever. It can also build Litematica schematics, refill items from
chests, eat when hungry and reconnect if a server kicks you.

Works on **Minecraft 26.3** with **Fabric**. Only you need it: it runs on your computer, not on the server.

---

## Install (about 5 minutes)

1. **Install Fabric** for Minecraft 26.3: download the installer from
   [fabricmc.net/use](https://fabricmc.net/use/installer/), run it, pick version **26.3**,
   loader **0.20.1** or newer, and click *Install*.
2. **Open your mods folder.** Start the Minecraft Launcher once with the new "fabric-loader" profile,
   then close the game. The folder is:
   - Windows: press `Win + R`, type `%appdata%\.minecraft\mods` and press Enter.
   - Mac: in Finder press `Cmd + Shift + G`, type `~/Library/Application Support/minecraft/mods`.
   (If the `mods` folder isn't there, create it.)
3. **Put these files in the mods folder:**
   - **Macro Recorder**: `macro-recorder-….jar` from the
     [latest build](https://github.com/allowyss50-max/macro-recorder/releases/tag/latest).
   - **Fabric API** for 26.3 from [Modrinth](https://modrinth.com/mod/fabric-api) (needed).
   - **Baritone** for Fabric from its
     [releases page](https://github.com/cabaletta/baritone/releases) (needed for walking to places
     and going to chests; recording and playing work without it).
   - **Mod Menu** from [Modrinth](https://modrinth.com/mod/modmenu) (optional: adds a settings button in the Mods list).
4. Start Minecraft with the **fabric-loader** profile and join a world. A welcome screen shows all keys.

---

## The keys

| Key | What it does |
|---|---|
| **P+R** | **Record.** Press to start, press again to stop and save. |
| **P+S** | **Play** your recording. Press again to stop. |
| **P+L** | **Loop** on/off: keep repeating until you stop it. |
| **P+Space** | **Pause** / continue. |
| **P+X** | **STOP** everything right away. |
| **P** | **Settings** and buttons for every tool. |
| **P+Q** | Task queue (a to-do list of recordings). |
| **P+B** | Schematics (Litematica files). |
| **P+E** | Recording editor. |
| **P+H** | Save a home (press it, then teleport home like you always do). |
| **P+V** | Show / hide the preview of where the build goes. |

**How combos work:** hold **P**, press the second key, let go. Tapping **P** alone opens the settings.
While you hold P the second key does not do its normal thing (P+S does not walk back, P+E does not open your inventory).
Also P+C: reconnect rules. While moving a build with a stick: arrow keys, Page Up/Down and Home.

**Change any key:** P → **⌨ Keys** tab. Click a key, then press the new one (Backspace = no key, Esc = keep it).
Every key is saved in `config/macrorecorder/keys.json`. **↺ Default keys** puts them all back.

You can change every key in the mod settings: tap **P** → **⌨ Keys**.
The welcome screen and the *Help & keys* button always show your current keys.

While something is running, a small badge in the **top-left corner** shows it:
a blinking red **●** while recording, a green **▶** while playing (with a progress bar),
a yellow **⏸** when paused.

---

## Your first recording

1. Stand somewhere and press **P+R**. You see **● REC** in the top-left corner.
2. Do something: place a few blocks, walk, mine.
3. Press **P+R** again. Your recording is saved.
4. Go back to where you started and press **P+S**. The mod does it again!
5. It is also kept in **P → My recordings**. There you can choose how many times it runs
   (**-** / **+**), pick which one plays, edit it, export it to share, or delete it.

### Build it somewhere else

Select a recording in *My recordings*, then hold a **stick**: you see a preview box.
Right-click a block to move the build there, sneak + right-click to turn it,
arrow keys and Page Up/Down to nudge it one block. Press **P+S** to build it there.

---

## The screens (press M)

| Button | What it's for |
|---|---|
| ☰ My recordings | Your saved recordings: select, repeat count, edit, export, delete. |
| ⌂ Homes | Your teleport homes. Green bed = saved. *Set again* if you moved a home. |
| ▦ Schematics | Build a `.litematic` file. Put files in `.minecraft/config/macrorecorder/schematics/`. |
| ⇅ Task queue | Recordings that run one after another. |
| ✎ Editor | Change a recording: move, repeat, mirror, turn, swap blocks, undo. |
| ⛏ Item sources | Where to get more of an item: a chest (or several) or `/shop`. |
| ✔ Check materials | See which items you have and which are missing before you start. |
| ↻ Reconnect | Join again after a kick, and get back from a server's lobby. |
| ❓ Help & keys | The welcome screen with every key. |

Hold your mouse over **any button** to see what it does.

---

## When something goes wrong

- The mod **always tells you why it stopped**, in chat and above the hotbar.
- Press **P+X** to stop everything at any moment.
- If you drop below **1 heart**, the mod leaves the world to keep you alive and tells you why.
- Your files are in `.minecraft/config/macrorecorder/` (recordings, homes, settings).
  To see the welcome screen again, delete the file `welcome_seen` there.
- Something crashed? Send the file `.minecraft/logs/latest.log`.

Only use the mod where automation is allowed (single player or your own server).
