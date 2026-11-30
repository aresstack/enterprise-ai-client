package com.aresstack.enterpriseai.proasteion.application.security;

import com.aresstack.enterpriseai.adyton.SecretMaterial;
import com.aresstack.enterpriseai.adyton.SecretProvider;
import com.aresstack.enterpriseai.adyton.SecretUnavailableException;
import com.aresstack.enterpriseai.adyton.SecretVault;
import com.aresstack.enterpriseai.adyton.VaultEntry;
import com.aresstack.enterpriseai.adyton.VaultEntryDraft;
import com.aresstack.enterpriseai.astu.security.SecretRef;
import com.aresstack.enterpriseai.proasteion.application.retry.RetryPolicy;
import org.junit.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;

/**
 * Die Hüllen um den Tresor reichen {@code changePassword} weiter, damit der KeePass-Adapter nur das Passwort ändert und
 * nicht über den verkürzten Entwurf (eine URL) speichert. Daten erfunden.
 */
public class ChangePasswordForwardingTest {

    @Test
    public void everyDecoratorForwardsTheChange() throws Exception {
        RecordingVault vault = new RecordingVault();
        new RetryingSecretProvider(vault, () -> RetryPolicy.of(0, 0)).changePassword("Obstladen", "neu1".toCharArray());
        new LiveSecretProvider(vault).changePassword("Obstladen", "neu2".toCharArray());
        new AskedSecretProvider(vault, (ref, label) -> null).changePassword("Obstladen", "neu3".toCharArray());
        assertEquals("Obstladen:neu1 Obstladen:neu2 Obstladen:neu3", vault.changes.trim());
        assertEquals("nie über den Entwurf gespeichert", 0, vault.saves);
    }

    /** Ein Tresor, der Passwortwechsel mitschreibt und Speichern zählt. */
    private static final class RecordingVault implements SecretProvider, SecretVault {
        String changes = "";
        int saves;

        @Override
        public SecretMaterial resolve(SecretRef ref) {
            return new SecretMaterial(ref, "kasse", "alt".toCharArray());
        }

        @Override
        public List<VaultEntry> list() {
            return Collections.emptyList();
        }

        @Override
        public VaultEntryDraft read(String title) {
            return new VaultEntryDraft(title, "kasse", "alt".toCharArray(), "https://obst.example", null);
        }

        @Override
        public void save(VaultEntryDraft entry) {
            saves++;
        }

        @Override
        public void changePassword(String title, char[] password) {
            changes += title + ":" + new String(password) + " ";
        }

        @Override
        public void create(VaultEntryDraft entry) {
            saves++;
        }

        @Override
        public void remove(String title) {
        }
    }
}
