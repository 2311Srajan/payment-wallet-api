package com.srajan.wallet.service;

import java.time.Instant;

/** Request and response shapes. Card numbers and CVVs appear only in TokeniseCardRequest. */
public final class Dtos {
    private Dtos() { }

    public record CreateWalletRequest(String ownerName) { }

    public record WalletResponse(Long id, String ownerName, String currency, long balance, Instant createdAt) { }

    public record TokeniseCardRequest(String cardNumber, Integer expiryMonth, Integer expiryYear, String cvv) {
        /** Never print the card number or CVV, even by accident in a log line. */
        @Override
        public String toString() {
            return "TokeniseCardRequest[cardNumber=****, expiry=" + expiryMonth + "/" + expiryYear + ", cvv=***]";
        }
    }

    public record CardResponse(String token, String brand, String last4, int expiryMonth, int expiryYear) { }

    public record TopUpRequest(Long amount, String cardToken) { }

    public record TopUpResult(Long transactionId, Long walletId, long amount, long balance, String card, Instant at) { }

    public record TransferRequest(Long fromWalletId, Long toWalletId, Long amount) { }

    public record TransferResult(Long debitTransactionId, Long creditTransactionId, Long fromWalletId, Long toWalletId,
                                 long amount, long fromBalance, Instant at) { }

    public record ErrorResponse(String error, String message) { }
}
