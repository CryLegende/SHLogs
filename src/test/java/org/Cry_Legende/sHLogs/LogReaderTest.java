package org.Cry_Legende.sHLogs;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogReaderTest {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");

    @TempDir
    Path dir;

    @Test
    void pagesFromTheEndAcrossBlocks() throws IOException {
        List<String> all = new ArrayList<>();
        for (int i = 0; i < 9000; i++) {
            all.add("ligne " + i + " é".repeat(i % 7));
        }
        Path file = Files.writeString(dir.resolve("f.yml"), String.join("\n", all) + "\n\n");
        assertEquals(all.subList(8990, 9000), LogReader.fromEnd(file, 0, 10).lines());
        assertTrue(LogReader.fromEnd(file, 0, 10).older());
        assertEquals(all.subList(3000, 3020), LogReader.fromEnd(file, 5980, 20).lines());
        assertEquals(all.subList(0, 5), LogReader.fromEnd(file, 8995, 20).lines());
        assertFalse(LogReader.fromEnd(file, 8995, 20).older());
        assertFalse(LogReader.fromEnd(file, 8980, 20).older());
        assertEquals(List.of(), LogReader.fromEnd(file, 20000, 20).lines());
    }

    @Test
    void windowsLineEndsAndNoLastNewline() throws IOException {
        Path file = Files.writeString(dir.resolve("g.yml"), "a\r\nb\r\nc");
        assertEquals(List.of("a", "b", "c"), LogReader.fromEnd(file, 0, 10).lines());
    }

    @Test
    void onlyTheWholeName() {
        assertTrue(LogReader.containsName("max -> kit", "max", 0));
        assertTrue(LogReader.containsName("ban max (triche), max.", "max", 0));
        assertFalse(LogReader.containsName("maxime -> kit", "max", 0));
        assertFalse(LogReader.containsName("big_max -> kit", "max", 0));
        assertFalse(LogReader.containsName(".max -> kit", "max", 0));
        assertTrue(LogReader.containsName("joueur: .max, slot", ".max", 0));
    }

    @Test
    void readsATypedMonth() {
        DateTimeFormatter month = DateTimeFormatter.ofPattern("yyyy-MM");
        assertEquals("2026-12", ShLogsCommand.month(month, "2026-12"));
        assertEquals("11-2026", ShLogsCommand.month(DateTimeFormatter.ofPattern("MM-yyyy"), "11-2026"));
        assertEquals(null, ShLogsCommand.month(month, "2026-13"));
        assertEquals(null, ShLogsCommand.month(month, "../x"));
        assertEquals(null, ShLogsCommand.month(month, "kit"));
    }

    private void log(String folder, String month, String file, String... lines) throws IOException {
        Path target = Files.createDirectories(dir.resolve(folder).resolve(month)).resolve(file + ".yml");
        Files.write(target, List.of(lines));
    }

    @Test
    void mergesEveryFileByDate() throws IOException {
        log("SHCrates", "2026-12", "cles", "[02/12/2026 10:00:00] Max : +1 clé", "[04/12/2026 10:00:00] Max : +2 clé",
                "[04/12/2026 11:00:00] Maxime : +9 clé");
        log("DeluxeMenus", "2026-12", "kit", "[03/12/2026 10:00:00] max -> Kit (.* [a-z])");
        log("DeluxeMenus", "2026-11", "kit", "[03/11/2026 10:00:00] Max -> Ancien");
        LogReader.Result all = LogReader.search(dir, "2026-12", "yml", "Max", null, DATE, 2, () -> true);
        assertEquals(3, all.total());
        assertEquals(List.of("max -> Kit (.* [a-z])", "Max : +2 clé"), all.hits().stream().map(LogReader.Hit::text).toList());
        assertEquals("DeluxeMenus/kit", all.hits().get(0).source());
        // le filtre porte sur le dossier ou sur la ligne, sans expression régulière
        assertEquals(2, LogReader.search(dir, "2026-12", "yml", "Max", "crates", DATE, 20, () -> true).total());
        assertEquals(1, LogReader.search(dir, "2026-12", "yml", "Max", "(.* [a-z])", DATE, 20, () -> true).total());
    }
}
