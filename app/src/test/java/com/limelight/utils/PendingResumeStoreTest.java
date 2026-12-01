package com.limelight.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public final class PendingResumeStoreTest {
    @Test
    public void savePeekClearLifecycle() {
        FakeStorage storage = new FakeStorage();
        PendingResumeStore store = new PendingResumeStore(storage);
        LaunchSnapshot desktop = new LaunchSnapshot(
                "192.168.0.115", 47989, 47984, 881448767, "Desktop",
                "id", "uuid", "pc", false, null, 1L);

        store.save(desktop);
        assertEquals(881448767, store.peek().appId);

        store.clear();
        assertNull(store.peek());
    }

    @Test
    public void saveOverwritesPreviousSession() {
        FakeStorage storage = new FakeStorage();
        PendingResumeStore store = new PendingResumeStore(storage);
        store.save(new LaunchSnapshot("h", 1, 2, 881448767, "Desktop",
                "id", "uuid", "pc", false, null, 1L));
        store.save(new LaunchSnapshot("h", 1, 2, 1093255277, "Steam Big Picture",
                "id", "uuid", "pc", false, null, 2L));

        assertEquals(1093255277, store.peek().appId);
        assertEquals("Steam Big Picture", store.peek().appName);
    }

    @Test
    public void emptyAndCorruptStorageReadAsEmpty() {
        FakeStorage storage = new FakeStorage();
        PendingResumeStore store = new PendingResumeStore(storage);

        storage.value = null;
        assertNull(store.peek());

        storage.value = "garbage";
        assertNull(store.peek());
    }

    @Test
    public void savingNullClears() {
        FakeStorage storage = new FakeStorage();
        PendingResumeStore store = new PendingResumeStore(storage);
        store.save(new LaunchSnapshot("h", 1, 2, 3, "a",
                "id", "uuid", "pc", false, null, 1L));

        store.save(null);

        assertNull(store.peek());
        assertEquals("", storage.value);
    }

    private static final class FakeStorage implements PendingResumeStore.Storage {
        private String value;

        @Override
        public String load() {
            return value;
        }

        @Override
        public void save(String value) {
            this.value = value;
        }
    }
}
