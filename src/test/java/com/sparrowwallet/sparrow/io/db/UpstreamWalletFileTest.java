package com.sparrowwallet.sparrow.io.db;

import com.sparrowwallet.sparrow.io.PersistenceType;
import com.sparrowwallet.sparrow.io.Storage;
import com.sparrowwallet.sparrow.io.StorageException;
import com.sparrowwallet.sparrow.io.UpstreamWalletFileException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Upstream Sparrow and this build number their wallet database migrations in one sequence. Upstream 2.5.7's version 11 is not this build's, and this
 * build's version 11 makes a file unreadable to upstream 2.5.7 and later. A wallet file's history says which it is, before anything in it changes.
 */
public class UpstreamWalletFileTest {
    private static final Path SQL_DIR = Path.of("src/main/resources/com/sparrowwallet/sparrow/sql");

    @TempDir
    private Path tempDir;

    @Test
    public void aNewFileIsNoOnesButOurs() {
        Assertions.assertNull(DbPersistence.getUpstreamKind(Map.of(), false));
    }

    @Test
    public void ourVersion11IsOurs() {
        Map<String, String> ours = history(10);
        ours.put("11", "UnifiedSigHash");
        ours.put("12", "TransactionMetadata");
        Assertions.assertNull(DbPersistence.getUpstreamKind(ours, true));
        Assertions.assertNull(DbPersistence.getUpstreamKind(ours, false), "ours, wherever it is kept");
    }

    @Test
    public void anotherVersion11IsUpstream257OrLater() {
        Map<String, String> upstream = history(10);
        upstream.put("11", "TransactionMetadata");
        Assertions.assertEquals(UpstreamWalletFileException.Kind.NEWER, DbPersistence.getUpstreamKind(upstream, false));
        Assertions.assertEquals(UpstreamWalletFileException.Kind.NEWER, DbPersistence.getUpstreamKind(upstream, true), "even in the wallets folder, as it cannot be migrated");
    }

    @Test
    public void noVersion11OutsideTheWalletsFolderIsUpstream256OrEarlier() {
        Assertions.assertEquals(UpstreamWalletFileException.Kind.OLDER, DbPersistence.getUpstreamKind(history(10), false));
        Assertions.assertNull(DbPersistence.getUpstreamKind(history(10), true), "a copy in the wallets folder, or one of this build's oldest files");
    }

    /**
     * A real file as upstream 2.5.7 leaves it, outside this build's wallets folder: refused as upstream's before it is migrated, and left as it was.
     */
    @Test
    public void aFileFromUpstream257IsRefusedUnchanged() throws Exception {
        File walletFile = createFile("upstream257", migrations(10, "V11__TransactionMetadata.sql"));
        Map<String, String> before = appliedHistory(walletFile);

        UpstreamWalletFileException exception = Assertions.assertThrows(UpstreamWalletFileException.class, () -> new Storage(PersistenceType.DB, walletFile).loadUnencryptedWallet());
        Assertions.assertEquals(UpstreamWalletFileException.Kind.NEWER, exception.getKind());
        Assertions.assertEquals(before, appliedHistory(walletFile), "the file was migrated");
    }

    @Test
    public void aFileFromUpstream256KeptElsewhereIsRefusedUnchanged() throws Exception {
        File walletFile = createFile("upstream256", migrations(10, null));
        Map<String, String> before = appliedHistory(walletFile);

        UpstreamWalletFileException exception = Assertions.assertThrows(UpstreamWalletFileException.class, () -> new Storage(PersistenceType.DB, walletFile).loadUnencryptedWallet());
        Assertions.assertEquals(UpstreamWalletFileException.Kind.OLDER, exception.getKind());
        Assertions.assertEquals(before, appliedHistory(walletFile), "the file was migrated");
        Assertions.assertFalse(before.containsKey("11"));
    }

    /**
     * Importing works on a temporary copy, so migrating it costs the original nothing. Past the check, this file has no wallet in it to load.
     */
    @Test
    public void anImportCopyOfAnUpstream256FileIsNotRefusedAsUpstreams() throws Exception {
        File walletFile = createFile("imported", migrations(10, null));
        Storage storage = new Storage(PersistenceType.DB, walletFile);
        storage.setOwnCopy(true);

        StorageException exception = Assertions.assertThrows(StorageException.class, storage::loadUnencryptedWallet);
        Assertions.assertFalse(exception instanceof UpstreamWalletFileException, exception.getMessage());
    }

    /**
     * Only this build's own wallets folder is trusted. A configured one can be the folder an upstream file is being opened from, set in the same action.
     */
    @Test
    public void aConfiguredWalletsFolderIsNotTrusted() {
        File previous = com.sparrowwallet.sparrow.io.Config.get().getWalletsDir();
        try {
            com.sparrowwallet.sparrow.io.Config.get().setWalletsDir(tempDir.toFile());
            Assertions.assertFalse(com.sparrowwallet.sparrow.io.UpstreamWallets.isInOwnWalletsFolder(new File(tempDir.toFile(), "wallet.mv.db")));
            Assertions.assertTrue(com.sparrowwallet.sparrow.io.UpstreamWallets.isInOwnWalletsFolder(new File(com.sparrowwallet.sparrow.io.UpstreamWallets.ownWalletsDir(), "wallet.mv.db")));
        } finally {
            com.sparrowwallet.sparrow.io.Config.get().setWalletsDir(previous);
        }
    }

    private static Map<String, String> history(int lastVersion) {
        Map<String, String> history = new LinkedHashMap<>();
        for(int version = 1; version <= lastVersion; version++) {
            history.put(Integer.toString(version), "Migration" + version);
        }
        return history;
    }

    /** A folder of this build's migrations up to lastVersion, plus upstream's own version 11 where one is named. */
    private Path migrations(int lastVersion, String upstreamVersion11) throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve("sql-" + lastVersion + "-" + upstreamVersion11));
        try(var files = Files.list(SQL_DIR)) {
            for(Path file : files.toList()) {
                String name = file.getFileName().toString();
                int version = Integer.parseInt(name.substring(1, name.indexOf("__")));
                if(version <= lastVersion) {
                    Files.copy(file, dir.resolve(name));
                }
            }
        }
        if(upstreamVersion11 != null) {
            //Upstream 2.5.7's version 11 is this build's V12, with the same content
            Files.copy(SQL_DIR.resolve("V12__TransactionMetadata.sql"), dir.resolve(upstreamVersion11));
        }
        return dir;
    }

    /**
     * The versions and descriptions the file records as applied. Opening an H2 file compacts it, so its bytes change whoever opens it; what upstream
     * reads is this history, which is what must stay as it was.
     */
    private static Map<String, String> appliedHistory(File walletFile) throws Exception {
        String base = walletFile.getPath().substring(0, walletFile.getPath().length() - ("." + PersistenceType.DB.getExtension()).length());
        Map<String, String> history = new LinkedHashMap<>();
        try(var connection = java.sql.DriverManager.getConnection("jdbc:h2:" + base + ";DATABASE_TO_UPPER=false;IFEXISTS=TRUE", "sa", "");
            var statement = connection.createStatement();
            var results = statement.executeQuery("select \"version\", \"description\" from \"wallet_master\".\"flyway_schema_history\" where \"success\" order by \"installed_rank\"")) {
            while(results.next()) {
                history.put(results.getString(1), results.getString(2));
            }
        }
        Assertions.assertFalse(history.isEmpty());
        return history;
    }

    private File createFile(String name, Path migrations) {
        Path base = tempDir.resolve(name);
        Flyway.configure().dataSource("jdbc:h2:" + base + ";DATABASE_TO_UPPER=false", "sa", "").locations("filesystem:" + migrations)
                .schemas("wallet_master").placeholderReplacement(false).load().migrate();
        File walletFile = new File(base + "." + PersistenceType.DB.getExtension());
        Assertions.assertTrue(walletFile.exists(), walletFile.toString());
        return walletFile;
    }
}
