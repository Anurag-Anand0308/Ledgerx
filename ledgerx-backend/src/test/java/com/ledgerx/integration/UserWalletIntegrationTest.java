package com.ledgerx.integration;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.user.dto.RecipientLookupDto;
import com.ledgerx.user.entity.User;
import com.ledgerx.user.entity.UserRole;
import com.ledgerx.user.service.UserService;
import com.ledgerx.wallet.dto.WalletDto;
import com.ledgerx.wallet.entity.WalletStatus;
import com.ledgerx.wallet.service.WalletService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Testcontainers
class UserWalletIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    private UserService userService;

    @Autowired
    private WalletService walletService;

    @Test
    void createsUserAndInrWalletAndEnforcesOwnership() {
        User alice = userService.createUser(
                "Alice Nair", "Alice@Example.com", "9876543211", "hashed-pw", UserRole.CUSTOMER
        );
        User bob = userService.createUser(
                "Bob Verma", "bob@example.com", "9876543212", "hashed-pw", UserRole.CUSTOMER
        );

        WalletDto aliceWallet = walletService.createWalletForUser(alice.getId());
        assertThat(aliceWallet.walletCode()).startsWith("LDX-W-");
        assertThat(aliceWallet.currency()).isEqualTo("INR");
        assertThat(aliceWallet.balance()).isEqualTo("0.00");
        assertThat(aliceWallet.status()).isEqualTo(WalletStatus.ACTIVE);

        // Case-insensitive duplicate email rejected
        assertThatThrownBy(() -> userService.createUser(
                "Alice Two", "alice@example.com", "9876543299", "hashed-pw", UserRole.CUSTOMER
        ))
                .isInstanceOf(LedgerXException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.DUPLICATE_RESOURCE);

        // Owner & ADMIN can read wallet
        assertThat(walletService.getWalletForViewer(aliceWallet.walletCode(), alice.getId(), UserRole.CUSTOMER).walletCode())
                .isEqualTo(aliceWallet.walletCode());
        assertThat(walletService.getWalletForViewer(aliceWallet.walletCode(), bob.getId(), UserRole.ADMIN).walletCode())
                .isEqualTo(aliceWallet.walletCode());

        // Another CUSTOMER is blocked (IDOR prevention)
        assertThatThrownBy(() -> walletService.getWalletForViewer(aliceWallet.walletCode(), bob.getId(), UserRole.CUSTOMER))
                .isInstanceOf(LedgerXException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);

        // Masked recipient lookup works via email, mobile, and wallet code
        RecipientLookupDto byEmail = walletService.lookupRecipient("ALICE@example.com");
        RecipientLookupDto byMobile = walletService.lookupRecipient("9876543211");
        RecipientLookupDto byCode = walletService.lookupRecipient(aliceWallet.walletCode().toLowerCase());

        assertThat(byEmail.walletCode()).isEqualTo(aliceWallet.walletCode());
        assertThat(byEmail.maskedName()).isEqualTo("A***e N***r");
        assertThat(byMobile).isEqualTo(byEmail);
        assertThat(byCode).isEqualTo(byEmail);
    }

    @Test
    void preventsDuplicateWalletForSameUser() {
        User carol = userService.createUser(
                "Carol Rao", "carol@example.com", "9876543213", "hashed-pw", UserRole.CUSTOMER
        );
        walletService.createWalletForUser(carol.getId());

        assertThatThrownBy(() -> walletService.createWalletForUser(carol.getId()))
                .isInstanceOf(LedgerXException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.DUPLICATE_RESOURCE);
    }
}
