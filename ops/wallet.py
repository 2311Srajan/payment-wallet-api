"""A very small client for the wallet API. Standard library only."""
import json
import os
import urllib.error
import urllib.request
import uuid

URL = os.environ.get("WALLET_URL", "http://localhost:8081")
TEST_CARD = "4111111111111111"  # A published test number, not a real card.


class ApiError(Exception):
    def __init__(self, status, body):
        super().__init__(f"HTTP {status}: {body}")
        self.status = status


def call(method, path, body=None, key=None, timeout=5):
    request = urllib.request.Request(URL + path, method=method)
    request.add_header("Content-Type", "application/json")
    if key:
        request.add_header("Idempotency-Key", key)
    data = json.dumps(body).encode() if body is not None else None
    try:
        with urllib.request.urlopen(request, data, timeout=timeout) as response:
            return json.load(response)
    except urllib.error.HTTPError as error:
        raise ApiError(error.code, error.read().decode()) from None


def new_wallet(owner):
    return call("POST", "/api/wallets", {"ownerName": owner})["id"]


def new_card():
    card = {"cardNumber": TEST_CARD, "expiryMonth": 12, "expiryYear": 2030, "cvv": "123"}
    return call("POST", "/api/cards", card)["token"]


def balance(wallet):
    return call("GET", f"/api/wallets/{wallet}")["balance"]


def top_up(wallet, card, amount, key=None):
    return call("POST", f"/api/wallets/{wallet}/topups", {"amount": amount, "cardToken": card}, key or str(uuid.uuid4()))


def transfer(source, target, amount):
    body = {"fromWalletId": source, "toWalletId": target, "amount": amount}
    return call("POST", "/api/transfers", body, str(uuid.uuid4()))
