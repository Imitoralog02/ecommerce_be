package com.neora.auth.account;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.OptBoolean;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/** Omitted new fields preserve existing values; explicit null clears them. */
public class UpdateProfileRequest {
    @NotBlank @Size(max = 100)
    private String fullName;
    @Size(max = 20)
    private String phone;
    @PastOrPresent
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "uuuu-MM-dd", lenient = OptBoolean.FALSE)
    private LocalDate birthday;
    private ProfileGender gender;
    @JsonIgnore
    private boolean birthdaySupplied;
    @JsonIgnore
    private boolean genderSupplied;

    public String getFullName() { return fullName; }
    public void setFullName(String value) { fullName = value; }
    public String getPhone() { return phone; }
    public void setPhone(String value) { phone = value; }
    public LocalDate getBirthday() { return birthday; }
    public void setBirthday(LocalDate value) { birthday = value; birthdaySupplied = true; }
    public ProfileGender getGender() { return gender; }
    public void setGender(ProfileGender value) { gender = value; genderSupplied = true; }
    public boolean birthdaySupplied() { return birthdaySupplied; }
    public boolean genderSupplied() { return genderSupplied; }
}
