<div align="center">
  <img src="src/main/resources/assets/chestmemory/icon.png" alt="ChestMemory Icon" width="96" />
  <h1>ChestMemory</h1>
  <p>A lightweight Minecraft Fabric mod that remembers chest contents and helps you find stored items instantly.</p>
  <p>
    <img src="https://img.shields.io/badge/Minecraft-26.3-62B47A?style=for-the-badge&logo=minecraft&logoColor=white" alt="Minecraft 26.3" />
    <img src="https://img.shields.io/badge/Loader-Fabric-DBD0B4?style=for-the-badge" alt="Fabric" />
    <img src="https://img.shields.io/badge/Java-25-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 25" />
    <img src="https://img.shields.io/github/license/abderahmanedev/chest-memory-mod?style=for-the-badge" alt="MIT License" />
    <img src="https://img.shields.io/github/v/release/abderahmanedev/chest-memory-mod?style=for-the-badge&label=Release" alt="Latest Release" />
  </p>
</div>

---

## Features

- **Automatic Container Capture:** Tracks and records container contents when you open them.
- **Search & Filtering UI:** Dedicated in-game search screen (`ChestMemorySearchScreen`) to locate items and matching chests.
- **3D In-World Highlighting:** Visually highlights matching chest positions inside the world.
- **HUD Overlay:** Displays active search and tracking details directly on screen.
- **Per-World & Dimension Storage:** Saves tracked container data separately across worlds and dimensions.
- **Customizable Settings & Keybinds:** Built-in settings screen with **Mod Menu** compatibility.
- **Bilingual Support:** Full localization included for **English (`en_us`)** and **Arabic (`ar_sa`)**.

## Project Structure

```text
src/main/java/com/abderrahmane/chestmemory/
  capture/   - Open container tracking and interaction capture
  compat/    - Mod Menu integration
  config/    - Configuration loading and defaults
  data/      - Database, serialization, and world/dimension key resolution
  input/     - Keybind registration
  render/    - 3D world chest highlighting and HUD overlay
  search/    - Query engine and active search state
  ui/        - In-game search and settings screens
```

## Requirements

- **Minecraft:** 26.3 *(see `gradle.properties` for exact Fabric Loader and API versions)*
- **Mod Loader:** Fabric
- **Java:** 25 *(for building from source)*
- **Optional:** Mod Menu *(for opening settings from the Mods screen)*

## Installation

1. Install **Fabric Loader** for Minecraft 26.3 (and **Fabric API** if required by your environment).
2. Download the latest `.jar` from the [Releases](https://github.com/abderahmanedev/chest-memory-mod/releases) page.
3. Place `chestmemory-x.x.x.jar` inside your `.minecraft/mods` folder.
4. Launch the game and open chests to start indexing your storage.

## Building from Source

```powershell
git clone [https://github.com/abderahmanedev/chest-memory-mod.git](https://github.com/abderahmanedev/chest-memory-mod.git)
cd chest-memory-mod
.\gradlew.bat clean build
```

Compiled JAR files are generated inside `build/libs/`.

Run the core unit tests:

```powershell
.\gradlew.bat test
```

## License

This project is licensed under the **MIT License** - see the [LICENSE](LICENSE) file for details.

## Author

**Abderrahmane** ([@abderahmanedev](https://github.com/abderahmanedev))  
Automation & Industrial Computing Engineering Student - University of Mohamed Khider Biskra, Algeria

- **Instagram:** [@eng_abderrahmane](https://www.instagram.com/eng_abderrahmane)
- **Email:** eng.abderahmane.dev@gmail.com