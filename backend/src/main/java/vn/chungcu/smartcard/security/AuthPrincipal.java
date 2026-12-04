package vn.chungcu.smartcard.security;

import java.util.UUID;

public sealed interface AuthPrincipal permits AuthPrincipal.AdminPrincipal, AuthPrincipal.GatePrincipal {

    record AdminPrincipal(UUID adminId, String username) implements AuthPrincipal {}

    record GatePrincipal(String gateId) implements AuthPrincipal {}
}
