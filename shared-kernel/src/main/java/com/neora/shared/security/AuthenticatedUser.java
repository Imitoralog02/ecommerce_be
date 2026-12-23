package com.neora.shared.security;
public record AuthenticatedUser(String id,String email,String role,long tokenVersion) {
    public AuthenticatedUser(String id,String email,String role){this(id,email,role,0);}
}
