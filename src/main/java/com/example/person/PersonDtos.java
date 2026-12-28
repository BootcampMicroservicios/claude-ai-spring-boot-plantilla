package com.example.person;

import jakarta.validation.constraints.*;
import java.time.LocalDate;

public final class PersonDtos {
    private PersonDtos() {}

    /** {@code version} is optional: when sent it must match the stored one (optimistic locking on PUT). */
    public record PersonRequest(
            @NotBlank @Size(max = 100) String firstName,
            @NotBlank @Size(max = 100) String lastName,
            @NotBlank @Email @Size(max = 255) String email,
            @Size(max = 50) String phone,
            @Past LocalDate birthDate,
            @Size(max = 255) String address,
            @Size(max = 100) String city,
            @Size(max = 100) String country,
            Long version) {}

    public record PersonResponse(
            Long id, Long version, String firstName, String lastName, String email, String phone,
            LocalDate birthDate, String address, String city, String country) {
        public static PersonResponse from(Person p) {
            return new PersonResponse(p.getId(), p.getVersion(), p.getFirstName(), p.getLastName(), p.getEmail(),
                    p.getPhone(), p.getBirthDate(), p.getAddress(), p.getCity(), p.getCountry());
        }
    }
}
