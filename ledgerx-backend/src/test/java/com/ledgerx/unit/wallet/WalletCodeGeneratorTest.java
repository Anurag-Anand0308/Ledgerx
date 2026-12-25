package com.ledgerx.unit.wallet;

import com.ledgerx.wallet.service.WalletCodeGenerator;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class WalletCodeGeneratorTest {

    private final WalletCodeGenerator generator = new WalletCodeGenerator();

    @Test
    void generatesUniqueReadableWalletCodes() {
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String code = generator.generate();
            assertThat(code).matches("^LDX-W-[2-9A-HJ-NP-Z]{10}$");
            codes.add(code);
        }
        assertThat(codes).hasSize(200);
    }
}
