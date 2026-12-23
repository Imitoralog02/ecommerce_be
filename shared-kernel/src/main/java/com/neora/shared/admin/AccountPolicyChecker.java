package com.neora.shared.admin;
import com.neora.shared.security.AuthenticatedUser;
public interface AccountPolicyChecker { void check(AuthenticatedUser user,String path,String method); }
