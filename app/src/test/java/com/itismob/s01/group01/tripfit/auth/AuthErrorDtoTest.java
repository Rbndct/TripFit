package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import com.itismob.s01.group01.tripfit.data.remote.dto.AuthErrorDto;

import org.junit.Test;

public class AuthErrorDtoTest {

    @Test
    public void parse_newShape_readsCodeErrorCodeAndMsg() {
        AuthErrorDto dto = AuthErrorDto.parse(
                "{\"code\":400,\"error_code\":\"invalid_credentials\",\"msg\":\"Invalid login credentials\"}");

        assertEquals(Integer.valueOf(400), dto.getCode());
        assertEquals("invalid_credentials", dto.getErrorCode());
        assertEquals("Invalid login credentials", dto.getMsg());
        assertNull(dto.getError());
    }

    @Test
    public void parse_legacyShape_readsErrorAndDescription() {
        AuthErrorDto dto = AuthErrorDto.parse(
                "{\"error\":\"invalid_grant\",\"error_description\":\"Invalid Refresh Token\"}");

        assertEquals("invalid_grant", dto.getError());
        assertEquals("Invalid Refresh Token", dto.getErrorDescription());
        assertNull(dto.getErrorCode());
        assertNull(dto.getCode());
    }

    @Test
    public void parse_codeGivenAsString_isStillRead() {
        assertEquals(Integer.valueOf(429), AuthErrorDto.parse("{\"code\":\"429\"}").getCode());
    }

    @Test
    public void parse_unparseableInput_givesAnEmptyDtoNeverNull() {
        String[] inputs = {null, "", "   ", "<html>Bad gateway</html>", "[1,2]", "\"text\"", "{\"error\":{\"x\":1}}"};
        for (String input : inputs) {
            AuthErrorDto dto = AuthErrorDto.parse(input);
            assertNull(input, dto.getErrorCode());
            assertNull(input, dto.getError());
            assertNull(input, dto.getCode());
        }
    }

    @Test
    public void toString_neverPrintsTheServerMessage() {
        AuthErrorDto dto = AuthErrorDto.parse("{\"error_code\":\"x\",\"msg\":\"user@example.test secret\"}");

        assertFalse(dto.toString().contains("user@example.test"));
    }
}
