package oracleformsplsqlextractor;

/**
 * Normalización conservadora de texto PL/SQL.
 * No reescribe sintaxis ni tokens: el formateo avanzado se realiza en el wrapper Python.
 */
public final class SQLFormatter {

    private SQLFormatter() {
        // Evita instanciación
    }

    /**
     * Devuelve una copia normalizada sin alterar el contenido de PL/SQL.
     */
    public static String format(String sql) {
        return canonical(sql);
    }

    /**
     * Formato canónico para exportaciones:
     * usa fin de línea \n, quita espacios al final de cada línea y elimina líneas en blanco.
     * Nunca cambia palabras, cadenas, comentarios u otros tokens.
     */
    public static String canonical(String sql) {
        if (sql == null) {
            return "";
        }
        String normalizado = sql.replace("\r\n", "\n").replace('\r', '\n');
        StringBuilder sb = new StringBuilder(normalizado.length());
        for (String linea : normalizado.split("\n", -1)) {
            String limpia = linea.replaceAll("[ \t]+$", "");
            if (!limpia.isEmpty()) {
                sb.append(limpia).append('\n');
            }
        }
        return sb.toString();
    }
}
