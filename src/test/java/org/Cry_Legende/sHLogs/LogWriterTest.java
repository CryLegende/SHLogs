package org.Cry_Legende.sHLogs;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogWriterTest {

    /** Aucun texte de joueur ne coupe une ligne du journal en deux, ni n'y laisse une couleur. */
    @Test
    void unMessageTientSurUneLigne() {
        assertEquals("Nina -> vend 1 diamant [01/01/2027 00:00:00] Cry -> don",
                LogWriter.clean("§aNina §r-> vend 1 diamant\n[01/01/2027 00:00:00] Cry -> don\r\n"));
        assertEquals("a b c d e", LogWriter.clean("a\u2028b\u2029c\u0085d\te"));
        assertEquals("été ✔", LogWriter.clean("été ✔"));
    }

    @Test
    void unFormatQuiNeSaitPasEcrireEstRefuseAuChargement() {
        assertNotNull(LogWriter.formatter("dd/MM/yyyy HH:mm:ss", false));
        assertNotNull(LogWriter.formatter("yyyy-MM", true));
        assertNull(LogWriter.formatter("pas un format", false));
        assertNull(LogWriter.formatter("yyyy-MM VV", true), "demande un fuseau");
        assertNull(LogWriter.formatter("yyyy/MM", true), "sortirait dans un sous-dossier");
    }

    @Test
    void unNomNeSortPasDuDossier() {
        assertTrue(LogWriter.isValidName("SHMod"));
        for (String name : new String[]{"", ".", "..", "../config", "a/b", "a\\b", "a\nb"}) {
            assertFalse(LogWriter.isValidName(name), name);
        }
    }

    @Test
    void lesMotsApresLaCommande() {
        assertArrayEquals(new String[]{"tail", "SHMod", ""}, ShLogsCommand.arguments("/shlogs tail SHMod "));
        assertArrayEquals(new String[]{""}, ShLogsCommand.arguments("SHLogs:shlogs "));
        assertNull(ShLogsCommand.arguments("/shlogs"));
        assertNull(ShLogsCommand.arguments("/shlogsx tail"));
        assertNull(ShLogsCommand.arguments("/mod shlogs "));
    }
}
