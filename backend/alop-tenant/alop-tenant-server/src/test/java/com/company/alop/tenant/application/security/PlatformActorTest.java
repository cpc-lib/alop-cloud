package com.company.alop.tenant.application.security;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class PlatformActorTest {
    @Test
    void requiresPositiveUserId() {
        assertEquals(42L, new PlatformActor(42L).userId());
        assertThrows(IllegalArgumentException.class, () -> new PlatformActor(0L));
        assertThrows(IllegalArgumentException.class, () -> new PlatformActor(-1L));
    }
}
