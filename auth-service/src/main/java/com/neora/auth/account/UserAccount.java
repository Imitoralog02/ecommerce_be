package com.neora.auth.account;
import java.time.Instant;
import java.time.LocalDate;
public record UserAccount(String id,String email,String passwordHash,String fullName,String phone,String role,Instant createdAt,Instant updatedAt,long securityVersion,LocalDate birthday,ProfileGender gender) {
    public UserAccount(String id,String email,String passwordHash,String fullName,String phone,String role,Instant createdAt,Instant updatedAt,long securityVersion){this(id,email,passwordHash,fullName,phone,role,createdAt,updatedAt,securityVersion,null,null);}
    public UserAccount(String id,String email,String passwordHash,String fullName,String phone,String role,Instant createdAt,Instant updatedAt){this(id,email,passwordHash,fullName,phone,role,createdAt,updatedAt,0);}
    public UserAccount withProfile(String name,String newPhone){return new UserAccount(id,email,passwordHash,name,newPhone,role,createdAt,Instant.now(),securityVersion,birthday,gender);}
}
