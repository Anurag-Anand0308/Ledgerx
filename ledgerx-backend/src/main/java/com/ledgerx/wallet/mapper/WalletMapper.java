package com.ledgerx.wallet.mapper;

import com.ledgerx.common.validation.MoneyUtils;
import com.ledgerx.wallet.dto.WalletDto;
import com.ledgerx.wallet.entity.Wallet;
import org.springframework.stereotype.Component;

@Component
public class WalletMapper {

    public WalletDto toDto(Wallet wallet) {
        return new WalletDto(
                wallet.getWalletCode(),
                wallet.getCurrency(),
                MoneyUtils.format(wallet.getBalance()),
                wallet.getStatus(),
                wallet.getFrozenReason(),
                wallet.getCreatedAt(),
                wallet.getUpdatedAt()
        );
    }
}
