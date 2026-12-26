package com.tomatolive.common;

import java.util.UUID;

public record AuthPrincipal(UUID id, Role role, String email) {
}
