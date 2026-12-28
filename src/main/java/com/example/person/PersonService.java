package com.example.person;

import com.example.person.PersonDtos.PersonRequest;
import com.example.person.PersonDtos.PersonResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

/**
 * Email uniqueness is enforced by the database constraint (no check-then-insert race);
 * a violation surfaces as DataIntegrityViolationException and is mapped to 409 by the API exception handler.
 * Personal data (emails) is deliberately never logged: only ids.
 */
@Service
@Transactional(readOnly = true)
public class PersonService {
    private static final Logger log = LoggerFactory.getLogger(PersonService.class);

    private final PersonRepository repo;

    public PersonService(PersonRepository repo) {
        this.repo = repo;
    }

    public Page<PersonResponse> findAll(Pageable pageable) {
        return repo.findAll(pageable).map(PersonResponse::from);
    }

    public PersonResponse findById(Long id) {
        return PersonResponse.from(get(id));
    }

    @Transactional
    public PersonResponse create(PersonRequest r) {
        var saved = repo.saveAndFlush(apply(new Person(), r));
        log.info("Created person id={}", saved.getId());
        return PersonResponse.from(saved);
    }

    @Transactional
    public PersonResponse update(Long id, PersonRequest r) {
        var p = get(id);
        if (r.version() != null && !r.version().equals(p.getVersion())) {
            log.warn("Rejected update of person id={}, stale version", id);
            throw new ObjectOptimisticLockingFailureException(Person.class, id);
        }
        var saved = repo.saveAndFlush(apply(p, r));
        log.info("Updated person id={}", id);
        return PersonResponse.from(saved);
    }

    @Transactional
    public void delete(Long id) {
        repo.delete(get(id));
        log.info("Deleted person id={}", id);
    }

    private Person get(Long id) {
        return repo.findById(id).orElseThrow(() -> {
            log.warn("Person id={} not found", id);
            return new PersonNotFoundException(id);
        });
    }

    private Person apply(Person p, PersonRequest r) {
        p.setFirstName(r.firstName().strip());
        p.setLastName(r.lastName().strip());
        p.setEmail(r.email().strip().toLowerCase(Locale.ROOT));
        p.setPhone(r.phone());
        p.setBirthDate(r.birthDate());
        p.setAddress(r.address());
        p.setCity(r.city());
        p.setCountry(r.country());
        return p;
    }
}
