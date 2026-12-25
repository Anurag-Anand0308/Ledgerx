package com.ledgerx.unit.user;

import com.ledgerx.user.service.PiiMasker;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PiiMaskerTest {

    @Test
    void masksNamesSafely() {
        assertThat(PiiMasker.maskName("Priya Verma")).isEqualTo("P***a V***a");
        assertThat(PiiMasker.maskName("Aarav")).isEqualTo("A***v");
        assertThat(PiiMasker.maskName("  Li   K  ")).isEqualTo("L* *");
        assertThat(PiiMasker.maskName("   ")).isEqualTo("***");
        assertThat(PiiMasker.maskName(null)).isEqualTo("***");
    }
}
