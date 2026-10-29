package io.cloudtrust.keycloak.restapi.email;

import io.cloudtrust.keycloak.Events;
import io.cloudtrust.keycloak.restapi.email.model.EmailModel;
import io.cloudtrust.keycloak.restapi.email.provider.FreeMarkerEmailAttachmentsSenderProvider;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import org.apache.commons.lang3.StringUtils;
import org.keycloak.email.EmailException;
import org.keycloak.events.EventBuilder;
import org.keycloak.events.EventType;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;
import org.keycloak.services.ErrorResponse;

import java.util.Locale;
import java.util.Map;

public class EmailSender {
    private EmailSender() {
    }

    public static Response sendMail(KeycloakSession session, UserModel user, EmailModel emailModel, Locale locale, Map<String, Object> attributes) {
        RealmModel realm = session.getContext().getRealm();
        return sendMail(session, realm, user, emailModel, locale, attributes);
    }

    public static Response sendMail(KeycloakSession session, RealmModel realm, UserModel user, EmailModel emailModel, Locale locale, Map<String, Object> attributes) {
        if (emailModel.getTheming() == null && emailModel.getBasicMessage() == null) {
            throw ErrorResponse.error("keycloak.email.basicMessageOrTheming.missing", Response.Status.BAD_REQUEST);
        }
        if (emailModel.getTheming() != null) {
            if (StringUtils.isBlank(emailModel.getTheming().getTemplate())) {
                throw ErrorResponse.error("keycloak.email.template.missing", Response.Status.BAD_REQUEST);
            }

            if (StringUtils.isBlank(emailModel.getTheming().getSubjectKey())) {
                throw ErrorResponse.error("keycloak.email.subject.missing", Response.Status.BAD_REQUEST);
            }
        }

        String receiverAddress = emailModel.getRecipient();
        EventBuilder eventBuilder = new EventBuilder(realm, session, session.getContext().getConnection());
        eventBuilder.event(EventType.CUSTOM_REQUIRED_ACTION)
                .detail("userId", user.getId())
                .detail("receiverAddress", receiverAddress);
        if (emailModel.getTheming() != null) {
            eventBuilder.detail("themeRealmName", emailModel.getTheming().getThemeRealmName())
                    .detail("locale", emailModel.getTheming().getLocale())
                    .detail("subjectKey", emailModel.getTheming().getSubjectKey())
                    .detail("template", emailModel.getTheming().getTemplate());
        }

        try {
            new FreeMarkerEmailAttachmentsSenderProvider(session)
                    .setSmtpConfig(realm.getSmtpConfig())
                    .setDefaultLocale(locale)
                    .send(emailModel, attributes);

            eventBuilder.detail(Events.CT_EVENT_TYPE, "EMAIL_SENT").success();
            return Response.noContent().build();
        } catch (EmailException e) {
            eventBuilder.detail(Events.CT_EVENT_TYPE, "EMAIL_SENDING_FAILURE").error("Failed to send email");
            throw new WebApplicationException("Can't send mail to " + emailModel.getRecipient(), e);
        }
    }
}
