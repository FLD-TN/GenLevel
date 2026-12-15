package com.dex.genlevel;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/** Levels of every player ({@code genlevel.db}), loaded at start-up, saved in the background. */
public final class Store {

    public static final class Data {
        public int level = 1;
        public long exp;
        public int rebirths;
        /** Premium Pass of this season (wiped with the season). */
        public boolean premium;
        /** Epoch day (daily.yml timezone) of the last rebirth, -1 = never: one rebirth a day (owner 15/12/2026). */
        public long rebirthDay = -1;
        public final Set<Integer> freeClaimed = new HashSet<>();
        public final Set<Integer> premiumClaimed = new HashSet<>();
    }

    private final Logger log;
    private Connection connection;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "GenLevel-DB");
        t.setDaemon(true);
        return t;
    });
    private final Map<UUID, Data> data = new HashMap<>();

    public Store(Logger log) {
        this.log = log;
    }

    public void open(File file) throws Exception {
        file.getParentFile().mkdirs();
        Class.forName("org.sqlite.JDBC");
        connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
        try (Statement st = connection.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS players (uuid TEXT PRIMARY KEY, level INTEGER NOT NULL, "
                    + "exp INTEGER NOT NULL, rebirths INTEGER NOT NULL, free TEXT NOT NULL, premium TEXT NOT NULL)");
            try {
                st.execute("ALTER TABLE players ADD COLUMN pass INTEGER NOT NULL DEFAULT 0");
            } catch (java.sql.SQLException alreadyThere) {
                // the column exists
            }
            try {
                st.execute("ALTER TABLE players ADD COLUMN rebirth_day INTEGER NOT NULL DEFAULT -1");
            } catch (java.sql.SQLException alreadyThere) {
                // the column exists
            }
            try (ResultSet rs = st.executeQuery("SELECT uuid, level, exp, rebirths, free, premium, pass, rebirth_day FROM players")) {
                while (rs.next()) {
                    Data d = new Data();
                    d.level = rs.getInt(2);
                    d.exp = rs.getLong(3);
                    d.rebirths = rs.getInt(4);
                    parse(rs.getString(5), d.freeClaimed);
                    parse(rs.getString(6), d.premiumClaimed);
                    d.premium = rs.getInt(7) != 0;
                    d.rebirthDay = rs.getLong(8);
                    data.put(UUID.fromString(rs.getString(1)), d);
                }
            }
        }
    }

    private static void parse(String s, Set<Integer> into) {
        if (s == null) return;
        for (String p : s.split(",")) {
            try {
                if (!p.isBlank()) into.add(Integer.parseInt(p.trim()));
            } catch (NumberFormatException ignored) {
                // skip
            }
        }
    }

    private static String join(Set<Integer> s) {
        StringBuilder sb = new StringBuilder();
        for (int i : s) {
            if (sb.length() > 0) sb.append(',');
            sb.append(i);
        }
        return sb.toString();
    }

    public Data get(UUID p) {
        return data.computeIfAbsent(p, k -> new Data());
    }

    public Map<UUID, Data> all() {
        return data;
    }

    public void save(UUID p) {
        Data d = get(p);
        String free = join(d.freeClaimed);
        String premium = join(d.premiumClaimed);
        int level = d.level;
        long exp = d.exp;
        int rebirths = d.rebirths;
        int pass = d.premium ? 1 : 0;
        long rebirthDay = d.rebirthDay;
        if (connection == null) return;
        executor.execute(() -> {
            try (PreparedStatement ps = connection.prepareStatement("INSERT OR REPLACE INTO players "
                    + "(uuid, level, exp, rebirths, free, premium, pass, rebirth_day) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, p.toString());
                ps.setInt(2, level);
                ps.setLong(3, exp);
                ps.setInt(4, rebirths);
                ps.setString(5, free);
                ps.setString(6, premium);
                ps.setInt(7, pass);
                ps.setLong(8, rebirthDay);
                ps.executeUpdate();
            } catch (Exception ex) {
                log.severe("Could not save level of " + p + ": " + ex.getMessage());
            }
        });
    }

    public void wipe() {
        data.clear();
        if (connection == null) return;
        executor.execute(() -> {
            try (Statement st = connection.createStatement()) {
                st.executeUpdate("DELETE FROM players");
            } catch (Exception ex) {
                log.severe("Could not wipe levels: " + ex.getMessage());
            }
        });
    }

    public void close() {
        executor.shutdown();
        try {
            executor.awaitTermination(20, TimeUnit.SECONDS);
            if (connection != null) connection.close();
        } catch (Exception ignored) {
            // closing anyway
        }
    }
}
