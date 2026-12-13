package com.notare.feature.passwordreset.dto.response;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** The reset token returned once a reset code is accepted. */
@Getter
@AllArgsConstructor
public class VerifyResetOtpResponse {
    private String resetToken;
}