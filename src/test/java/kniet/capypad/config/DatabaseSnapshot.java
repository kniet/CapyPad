package kniet.capypad.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Every row of every application table at one moment, comparable by {@link #equals}, so a test can state that a
 * request changed nothing anywhere. The tables are read from {@code information_schema}, so a table added by a
 * future migration is covered without anyone listing it; only the Liquibase bookkeeping tables are left out.
 *
 * <p>Each table is kept as a sorted list of its rows, every column included, timestamps too, so the order a query
 * happens to return rows in never makes two equal states differ.
 */
final class DatabaseSnapshot {

    private static final String TABLES_QUERY = "SELECT table_name FROM information_schema.tables"
            + " WHERE table_schema = current_schema() AND table_type = 'BASE TABLE'"
            + " AND table_name NOT IN ('databasechangelog', 'databasechangeloglock')"
            + " ORDER BY table_name";

    private final Map<String, List<String>> rowsByTable;

    private DatabaseSnapshot(Map<String, List<String>> rowsByTable) {
        this.rowsByTable = rowsByTable;
    }

    /** Reads every row of every application table. */
    static DatabaseSnapshot take(JdbcTemplate jdbcTemplate) {
        Map<String, List<String>> rowsByTable = new TreeMap<>();
        for (String table : jdbcTemplate.queryForList(TABLES_QUERY, String.class)) {
            List<String> rows = new ArrayList<>();
            // The name comes from information_schema, not from input; quoting keeps any name a single identifier.
            for (Map<String, Object> row : jdbcTemplate.queryForList("SELECT * FROM \"" + table + "\"")) {
                rows.add(describe(row));
            }
            Collections.sort(rows);
            rowsByTable.put(table, List.copyOf(rows));
        }
        return new DatabaseSnapshot(Collections.unmodifiableMap(rowsByTable));
    }

    /** The names of the tables in this snapshot, sorted. */
    List<String> tables() {
        return List.copyOf(rowsByTable.keySet());
    }

    /** The number of rows of {@code table}, or 0 when the snapshot has no such table. */
    int rowCount(String table) {
        return rowsByTable.getOrDefault(table, List.of()).size();
    }

    /**
     * Describes how this snapshot differs from {@code before}, naming each changed table with the rows only one of
     * the two holds; empty when nothing changed.
     */
    String changesSince(DatabaseSnapshot before) {
        TreeSet<String> tables = new TreeSet<>(rowsByTable.keySet());
        tables.addAll(before.rowsByTable.keySet());
        List<String> changes = new ArrayList<>();
        for (String table : tables) {
            List<String> beforeRows = before.rowsByTable.getOrDefault(table, List.of());
            List<String> afterRows = rowsByTable.getOrDefault(table, List.of());
            if (!beforeRows.equals(afterRows)) {
                List<String> removed = new ArrayList<>(beforeRows);
                afterRows.forEach(removed::remove);
                List<String> added = new ArrayList<>(afterRows);
                beforeRows.forEach(added::remove);
                changes.add("table " + table + ": added " + added + ", removed " + removed);
            }
        }
        return String.join("; ", changes);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof DatabaseSnapshot snapshot && rowsByTable.equals(snapshot.rowsByTable);
    }

    @Override
    public int hashCode() {
        return Objects.hash(rowsByTable);
    }

    @Override
    public String toString() {
        return rowsByTable.toString();
    }

    /** One row as text with its columns sorted by name, so the column order of the query does not matter either. */
    private static String describe(Map<String, Object> row) {
        Map<String, String> columns = new TreeMap<>();
        row.forEach((column, value) ->
                columns.put(column, value instanceof byte[] bytes ? Arrays.toString(bytes) : String.valueOf(value)));
        return columns.toString();
    }
}
