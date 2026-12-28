package com.example.person;

public class PersonNotFoundException extends RuntimeException {
    public PersonNotFoundException(Long id) {
        super("Person %d not found".formatted(id));
    }
}
