package com.aditya.clippy.security;

/** Authenticated principal rebuilt from JWT claims on every request (no DB lookup). */
public record AuthUser(Long id, String email) {}
