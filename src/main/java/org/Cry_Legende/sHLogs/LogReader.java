package org.Cry_Legende.sHLogs;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;
import java.util.function.BooleanSupplier;

/**
 * Lecture des journaux, hors du fil principal. Rien n'est jamais chargé en entier : la mémoire ne dépend que du nombre de
 * lignes demandées, pas de la taille des fichiers.
 */
final class LogReader {

    private static final int BLOCK = 64 * 1024;

    private LogReader() {
    }

    /** Une page en partant de la fin ; {@code older} : il reste des lignes plus anciennes. */
    record Page(List<String> lines, boolean older) {
    }

    /**
     * Les {@code count} lignes qui précèdent les {@code skip} dernières lignes non vides, dans l'ordre du fichier.
     * Le fichier est lu par blocs depuis la fin, et seulement aussi loin que nécessaire.
     */
    static Page fromEnd(Path path, long skip, int count) throws IOException {
        List<String> newestFirst = new ArrayList<>();
        long seen = 0;
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "r")) {
            long position = file.length();
            byte[] carry = new byte[0];
            while (position > 0) {
                int size = (int) Math.min(position, BLOCK);
                position -= size;
                byte[] buffer = new byte[size + carry.length];
                file.seek(position);
                file.readFully(buffer, 0, size);
                System.arraycopy(carry, 0, buffer, size, carry.length);
                int end = buffer.length;
                for (int i = end - 1; i >= -1; i--) {
                    // le début du bloc n'est une fin de ligne que s'il est le début du fichier
                    if (i >= 0 ? buffer[i] != '\n' : position > 0) {
                        continue;
                    }
                    int length = end - i - 1;
                    if (length > 0 && buffer[end - 1] == '\r') {
                        length--;
                    }
                    end = Math.max(0, i);
                    if (length <= 0) {
                        continue;
                    }
                    if (newestFirst.size() == count) {
                        Collections.reverse(newestFirst);
                        return new Page(newestFirst, true);
                    }
                    if (seen++ >= skip) {
                        newestFirst.add(new String(buffer, i + 1, length, StandardCharsets.UTF_8));
                    }
                }
                carry = new byte[end];
                System.arraycopy(buffer, 0, carry, 0, end);
            }
        }
        Collections.reverse(newestFirst);
        return new Page(newestFirst, false);
    }

    /** Une ligne trouvée ; {@code text} est la ligne sans sa date. */
    record Hit(long time, long order, String source, String date, String text) {
    }

    /** {@code total} : lignes trouvées en tout ; {@code complete} : faux si la recherche a été arrêtée avant la fin. */
    record Result(List<Hit> hits, long total, boolean complete) {
    }

    /**
     * Cherche le pseudo entier dans tous les journaux d'un mois. Garde les lignes les plus récentes, au plus
     * {@code keep}, rendues de la plus ancienne à la plus récente.
     *
     * @param word filtre facultatif : le nom « dossier/fichier » ou la ligne doit le contenir (sans regex)
     * @param goOn faux arrête la recherche (temps dépassé, plugin arrêté)
     */
    static Result search(Path root, String month, String extension, String name, String word, DateTimeFormatter lineDate,
                         int keep, BooleanSupplier goOn) throws IOException {
        Comparator<Hit> byDate = Comparator.<Hit>comparingLong(Hit::time).thenComparingLong(Hit::order);
        PriorityQueue<Hit> newest = new PriorityQueue<>(byDate);
        String needle = name.toLowerCase(Locale.ROOT);
        String filter = word == null ? null : word.toLowerCase(Locale.ROOT);
        long total = 0;
        boolean complete = true;
        String suffix = "." + extension;
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> folders = Files.newDirectoryStream(root, Files::isDirectory)) {
            for (Path folder : folders) {
                Path monthFolder = folder.resolve(month);
                if (!Files.isDirectory(monthFolder)) {
                    continue;
                }
                try (DirectoryStream<Path> entries = Files.newDirectoryStream(monthFolder, Files::isRegularFile)) {
                    entries.forEach(path -> {
                        if (path.getFileName().toString().endsWith(suffix)) {
                            files.add(path);
                        }
                    });
                }
            }
        }
        Collections.sort(files);
        long order = 0;
        for (Path path : files) {
            if (!complete) {
                break;
            }
            String file = path.getFileName().toString();
            String source = path.getParent().getParent().getFileName() + "/" + file.substring(0, file.length() - suffix.length());
            boolean sourceMatches = filter == null || source.toLowerCase(Locale.ROOT).contains(filter);
            // InputStreamReader remplace un octet invalide au lieu d'abandonner le fichier
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(Files.newInputStream(path), StandardCharsets.UTF_8), BLOCK)) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if ((++order & 0x3FFF) == 0 && !goOn.getAsBoolean()) {
                        complete = false;
                        break;
                    }
                    String lower = line.toLowerCase(Locale.ROOT);
                    int end = line.startsWith("[") ? line.indexOf("] ") : -1;
                    if (!containsName(lower, needle, end < 0 ? 0 : end + 2)
                            || !sourceMatches && !lower.contains(filter)) {
                        continue;
                    }
                    total++;
                    String date = end < 0 ? "" : line.substring(1, end);
                    newest.add(new Hit(time(date, lineDate), order, source, date, end < 0 ? line : line.substring(end + 2)));
                    if (newest.size() > keep) {
                        newest.poll();
                    }
                }
            } catch (java.nio.file.NoSuchFileException ignored) {
                // fichier retiré pendant la recherche
            }
        }
        List<Hit> hits = new ArrayList<>(newest);
        hits.sort(byDate);
        return new Result(hits, total, complete);
    }

    /** Vrai si le pseudo est là en entier : « Max » ne trouve ni « Maxime », ni « Big_Max », ni le Bedrock « .Max ». */
    static boolean containsName(String line, String name, int from) {
        for (int i = line.indexOf(name, from); i >= 0; i = line.indexOf(name, i + 1)) {
            boolean before = i == 0 || !partOfName(line.charAt(i - 1)) && line.charAt(i - 1) != '.';
            int after = i + name.length();
            if (before && (after >= line.length() || !partOfName(line.charAt(after)))) {
                return true;
            }
        }
        return false;
    }

    private static boolean partOfName(char c) {
        return c == '_' || Character.isLetterOrDigit(c);
    }

    private static long time(String date, DateTimeFormatter lineDate) {
        try {
            return LocalDateTime.parse(date, lineDate).toEpochSecond(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            return 0;
        }
    }
}
