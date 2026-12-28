/*
 * Zalith Launcher 2
 * Copyright (C) 2025-2026 MovTery <movtery228@qq.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0.txt>.
 */

package com.movtery.zalithlauncher.bridge;

// Modified for Obsidian: the engine's natives live in one folder of the app's files
// (Obsidian keeps its APK libraries unextracted), loaded by full path with their
// dependencies first. ByteHook stays in the APK and loads by name.
public class NativeLibraryLoader {
    /** Set by JavaEngine.prepareNatives before any bridge class is touched. */
    public static volatile String directory;

    private static void load(String name) {
        String dir = directory;
        if (dir == null) throw new IllegalStateException("Java engine natives not prepared");
        System.load(dir + "/lib" + name + ".so");
    }

    public static void loadPojavLib() {
        load("driver_helper");
        load("pojavexec");
    }

    public static void loadExitHookLib() {
        loadPojavLib();
        System.loadLibrary("bytehook");
        load("exithook");
    }

    public static void loadPojavAWTLib() {
        load("pojavexec_awt");
    }
}
