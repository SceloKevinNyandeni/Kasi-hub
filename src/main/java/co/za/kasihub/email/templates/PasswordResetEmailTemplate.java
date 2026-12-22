package co.za.kasihub.email.templates;

import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

@Component
public class PasswordResetEmailTemplate {

    public String buildVerificationCodeSubject() {
        return "Your Kasi Hub password reset code";
    }

    public String buildVerificationCodeHtml(String recipientName, String verificationCode, long expiryMinutes) {
        String greeting = (recipientName != null && !recipientName.isBlank())
                ? "Hi " + HtmlUtils.htmlEscape(recipientName.trim()) + ","
                : "Hi there,";
        String safeCode = HtmlUtils.htmlEscape(verificationCode);

        return """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                  <meta charset="UTF-8" />
                  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                  <title>Kasi Hub Password Reset</title>
                </head>
                <body style="margin:0;padding:0;background-color:#F8FAFC;font-family:'Poppins',-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;color:#0F172A;">
                  <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="background-color:#F8FAFC;padding:32px 16px;">
                    <tr>
                      <td align="center">
                        <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="max-width:520px;background-color:#FFFFFF;border:1px solid #CBD5E1;border-radius:16px;overflow:hidden;">
                          <tr>
                            <td style="padding:24px 28px;border-bottom:1px solid #E2E8F0;background-color:#FFFFFF;">
                              <span style="font-size:22px;font-weight:700;letter-spacing:-0.02em;color:#0F172A;">Kasi</span>
                              <span style="font-size:22px;font-weight:700;letter-spacing:-0.02em;color:#0077A8;"> Hub</span>
                            </td>
                          </tr>
                          <tr>
                            <td style="padding:28px;">
                              <p style="margin:0 0 12px 0;font-size:15px;font-weight:600;color:#0F172A;">%s</p>
                              <p style="margin:0 0 20px 0;font-size:14px;line-height:1.6;color:#334155;">
                                We received a request to reset the password for your Kasi Hub account. Enter the verification code below to continue:
                              </p>
                              <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="margin:0 0 20px 0;">
                                <tr>
                                  <td align="center" style="background-color:#EBF6FA;border:1px solid #BCE3F2;border-radius:12px;padding:18px 20px;">
                                    <span style="font-family:monospace;font-size:32px;font-weight:700;letter-spacing:8px;color:#0F172A;">%s</span>
                                  </td>
                                </tr>
                              </table>
                              <p style="margin:0 0 12px 0;font-size:13px;line-height:1.6;color:#334155;">
                                <strong>This code expires in %d minutes</strong> and can only be used once.
                              </p>
                              <p style="margin:0 0 12px 0;font-size:13px;line-height:1.6;color:#991B1B;background-color:#FEF2F2;border:1px solid #FECACA;border-radius:10px;padding:12px 14px;">
                                Never share this code with anyone. Kasi Hub support will never ask you for your verification code.
                              </p>
                              <p style="margin:16px 0 0 0;font-size:12px;line-height:1.6;color:#64748B;">
                                If you did not request a password reset, you can safely ignore this email—your current password will remain unchanged.
                              </p>
                            </td>
                          </tr>
                          <tr>
                            <td style="padding:16px 28px;background-color:#F8FAFC;border-top:1px solid #E2E8F0;font-size:11px;color:#64748B;text-align:center;">
                              Kasi Hub Community Platform &middot; Security Notification
                            </td>
                          </tr>
                        </table>
                      </td>
                    </tr>
                  </table>
                </body>
                </html>
                """.formatted(greeting, safeCode, expiryMinutes);
    }

    public String buildPasswordChangedSubject() {
        return "Your Kasi Hub password was changed";
    }

    public String buildPasswordChangedHtml(String recipientName) {
        String greeting = (recipientName != null && !recipientName.isBlank())
                ? "Hi " + HtmlUtils.htmlEscape(recipientName.trim()) + ","
                : "Hi there,";

        return """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                  <meta charset="UTF-8" />
                  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                  <title>Kasi Hub Password Updated</title>
                </head>
                <body style="margin:0;padding:0;background-color:#F8FAFC;font-family:'Poppins',-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;color:#0F172A;">
                  <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="background-color:#F8FAFC;padding:32px 16px;">
                    <tr>
                      <td align="center">
                        <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="max-width:520px;background-color:#FFFFFF;border:1px solid #CBD5E1;border-radius:16px;overflow:hidden;">
                          <tr>
                            <td style="padding:24px 28px;border-bottom:1px solid #E2E8F0;background-color:#FFFFFF;">
                              <span style="font-size:22px;font-weight:700;letter-spacing:-0.02em;color:#0F172A;">Kasi</span>
                              <span style="font-size:22px;font-weight:700;letter-spacing:-0.02em;color:#0077A8;"> Hub</span>
                            </td>
                          </tr>
                          <tr>
                            <td style="padding:28px;">
                              <p style="margin:0 0 12px 0;font-size:15px;font-weight:600;color:#0F172A;">%s</p>
                              <p style="margin:0 0 16px 0;font-size:14px;line-height:1.6;color:#334155;">
                                Your Kasi Hub account password has been successfully changed. You can now sign in using your new password.
                              </p>
                              <p style="margin:0;font-size:13px;line-height:1.6;color:#991B1B;background-color:#FEF2F2;border:1px solid #FECACA;border-radius:10px;padding:12px 14px;">
                                If you did not make this change, please reset your password immediately and review your account security.
                              </p>
                            </td>
                          </tr>
                          <tr>
                            <td style="padding:16px 28px;background-color:#F8FAFC;border-top:1px solid #E2E8F0;font-size:11px;color:#64748B;text-align:center;">
                              Kasi Hub Community Platform &middot; Security Notification
                            </td>
                          </tr>
                        </table>
                      </td>
                    </tr>
                  </table>
                </body>
                </html>
                """.formatted(greeting);
    }
}
