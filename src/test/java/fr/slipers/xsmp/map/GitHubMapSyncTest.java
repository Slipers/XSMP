package fr.slipers.xsmp.map;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GitHubMapSyncTest {

    private static final String TOKEN = "AbCdEfGhIjKlMnOpQrStUvWxYz012345";

    @Test
    void sameDerivationAsTheWebPage() {
        // Valeurs calculées avec sha256sum : la page web (WebCrypto SHA-256) trouve les mêmes
        assertEquals("aab2675cc763dd329418a2f2cdd28b97", GitHubMapSync.id(TOKEN));
        assertEquals("daa3d385b77dc50dbe82b1a854f882c597cd6c1551dceb6f5b8e46417c00097c", GitHubMapSync.hex(GitHubMapSync.key(TOKEN)));
        assertNotEquals(GitHubMapSync.id(TOKEN), GitHubMapSync.id(TOKEN + "x"));
        assertFalse(GitHubMapSync.id(TOKEN).contains(TOKEN));
    }

    @Test
    void encryptionRoundTrip() throws GeneralSecurityException {
        GitHubMapSync sync = new GitHubMapSync(null, null, new File("build"));
        byte[] key = GitHubMapSync.key(TOKEN);
        byte[] plain = "{\"name\":\"Slipers\"}".getBytes(StandardCharsets.UTF_8);
        byte[] a = sync.encrypt(plain, key);
        byte[] b = sync.encrypt(plain, key);
        // IV (12) + texte + tag (16), IV différent à chaque fois
        assertEquals(12 + plain.length + 16, a.length);
        assertFalse(java.util.Arrays.equals(a, b));
        assertArrayEquals(plain, GitHubMapSync.decrypt(a, key));
        // Mauvaise clé (autre lien) : illisible
        assertThrows(GeneralSecurityException.class, () -> GitHubMapSync.decrypt(a, GitHubMapSync.key(TOKEN + "x")));
    }

    @Test
    void viewerPageMatchesTheFormat() throws Exception {
        String page = Files.readString(Path.of("web/carte/index.html"));
        assertTrue(page.contains("'xsmp-carte:id:'"));
        assertTrue(page.contains("'xsmp-carte:cle:'"));
        assertTrue(page.contains("'AES-GCM'"));
        assertTrue(page.contains("raw.githubusercontent.com"));
        assertTrue(page.contains("'i/' + mapId + '.bin'"));
    }
}
