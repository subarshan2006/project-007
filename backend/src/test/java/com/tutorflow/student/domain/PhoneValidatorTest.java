package com.tutorflow.student.domain;

import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PhoneValidatorTest {

    @Test
    void normalizesValidPhoneNumbersAndRejectsInvalidFormats() {
        assertThat(PhoneValidator.normalizeRequired("+91 (987) 654-3210", "primaryPhone"))
                .isEqualTo("+919876543210");
        assertThat(PhoneValidator.normalizeRequired("9876543210", "primaryPhone"))
                .isEqualTo("9876543210");
        assertThat(PhoneValidator.normalizeOptional("   ", "secondaryPhone"))
                .isNull();

        assertThatThrownBy(() -> PhoneValidator.normalizeRequired("12345", "primaryPhone"))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).errorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));

        assertThatThrownBy(() -> PhoneValidator.normalizeRequired("not-a-phone", "primaryPhone"))
                .isInstanceOf(ApiException.class);

        assertThatThrownBy(() -> PhoneValidator.normalizeRequired("+0012345678", "primaryPhone"))
                .isInstanceOf(ApiException.class);
    }
}
