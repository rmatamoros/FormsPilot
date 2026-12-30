/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package oracleformsplsqlextractor;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;
import oracle.forms.jdapi.*;

/**
 *
 * @author rmatamoros
 */
    public class FileHelper {
        private static final Logger LOG = Logger.getLogger(OracleFormsPLSQLExtractor.class.getName());
        static void writeStringToFile(Path destino, String content) throws IOException {
            Objects.requireNonNull(destino, "Destino no puede ser null");
            if (destino.getParent() != null) {
                Files.createDirectories(destino.getParent());
            }
            Files.write(destino, content == null ? new byte[0] : content.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        }

        static void safeDeleteIfExists(Path p) {
            try {
                if (Files.exists(p)) Files.delete(p);
            } catch (IOException ex) {
                LOG.log(Level.WARNING, "No se pudo borrar: " + p, ex);
            }
        }

        static void clearFolderIfExists(Path folder) {
            try {
                if (Files.exists(folder)) {
                    Files.walk(folder, FileVisitOption.FOLLOW_LINKS)
                         .sorted(Comparator.reverseOrder())
                         .forEach(p -> {
                             try {
                                 Files.deleteIfExists(p);
                             } catch (IOException ex) {
                                 LOG.log(Level.WARNING, "No se pudo borrar: " + p, ex);
                             }
                         });
                }
            } catch (IOException ex) {
                LOG.log(Level.WARNING, "Error limpiando folder: " + folder, ex);
            }
        }

        static String safeText(String s, String defaultText) {
            if (s == null) return defaultText == null ? "<NULO>" : defaultText;
            String r = s.trim();
            return r.isEmpty() ? (defaultText == null ? "<NULO>" : defaultText) : r;
        }
    }