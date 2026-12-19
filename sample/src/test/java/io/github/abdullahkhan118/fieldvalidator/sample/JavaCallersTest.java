package io.github.abdullahkhan118.fieldvalidator.sample;

import io.github.abdullahkhan118.fieldvalidator.runtime.ValidationException;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Java code goes through the same constructors, functions and setters, so it gets the same checks: the validation
 * is part of the Kotlin class's bytecode, not of the Kotlin caller.
 */
class JavaCallersTest {

    @Test
    void constructorsAreChecked() {
        assertEquals(2, new Mailing(List.of("a@b.co", "c@d.co"), java.util.Map.of()).getRecipients().size());
        ValidationException e = assertThrows(ValidationException.class, () -> new Mailing(List.of("nope"), java.util.Map.of()));
        assertEquals("Mailing.recipients[0]: must be a valid email address", e.getMessage());
    }

    @Test
    void settersAreChecked() {
        Account account = new Account(100);
        ValidationException e = assertThrows(ValidationException.class, () -> account.setBalanceCents(-1));
        assertEquals("balanceCents", e.getResult().getErrors().get(0).getField());
        assertEquals(100, account.getBalanceCents());
    }

    @Test
    void functionsAreChecked() {
        ValidationException e = assertThrows(ValidationException.class, () -> ShowcaseKt.transfer("alice", "bob", 0.0));
        assertEquals("transfer.amount: must be greater than 0.0", e.getMessage());
    }

    @Test
    void customConstraintsAreChecked() {
        assertThrows(ValidationException.class, () -> new Payee("Ada", "not an iban"));
    }
}
