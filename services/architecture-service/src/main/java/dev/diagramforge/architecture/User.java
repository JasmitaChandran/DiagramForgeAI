package dev.diagramforge.architecture;

import java.util.UUID;

record User(UUID id, String email, String hash) {
    @Override public String toString() { return "User[" + id + "]"; }
}
