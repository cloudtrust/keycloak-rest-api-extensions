package io.cloudtrust.keycloak.restapi.services.resource.api;

import jakarta.ws.rs.NotAuthorizedException;
import jakarta.ws.rs.core.HttpHeaders;
import org.jboss.logging.Logger;
import org.keycloak.Config;
import org.keycloak.common.util.Encode;
import org.keycloak.jose.jws.JWSInput;
import org.keycloak.jose.jws.JWSInputException;
import org.keycloak.models.Constants;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.protocol.oidc.mappers.AdminApiAudienceMapper;
import org.keycloak.representations.AccessToken;
import org.keycloak.services.managers.AppAuthManager;
import org.keycloak.services.managers.AuthenticationManager;
import org.keycloak.services.managers.RealmManager;
import org.keycloak.services.resources.admin.AdminAuth;
import org.keycloak.util.TokenUtil;

public class ApiCommon {
    private static final Logger LOG = Logger.getLogger(ApiCommon.class);

    /**
     * Key of the session attribute where Keycloak's AdminRoot stores the authenticated AdminAuth (private in AdminRoot);
     * read by AdminRoot#getRealmAdminAuth, used by Keycloak's DefaultPermissions
     */
    static final String ADMIN_AUTH_KEY = "AdminRoot.adminAuth";

    private ApiCommon() {}
    /*
     * Copied/pasted from org.keycloak.services.resources.admin.AdminRoot#authenticateRealmAdminRequest (synced with Keycloak 26.8.2, including the audience and scope check of the Admin REST API,
     * which can be disabled with the same option: --spi-admin--audience-check-enabled=false).
     * Our difference: the headers are a parameter (AdminRoot reads them from the session context).
     */
    public static AdminAuth authenticateRealmAdminRequest(KeycloakSession session, HttpHeaders headers) {
        String tokenString = AppAuthManager.extractAuthorizationHeaderToken(headers);
        if (tokenString == null) throw new NotAuthorizedException("Bearer");
        AccessToken token;
        try {
            JWSInput input = new JWSInput(tokenString);
            token = input.readJsonContent(AccessToken.class);
        } catch (JWSInputException e) {
            throw new NotAuthorizedException("Bearer token format error");
        }
        String realmName = Encode.decodePath(token.getIssuer().substring(token.getIssuer().lastIndexOf('/') + 1));
        RealmManager realmManager = new RealmManager(session);
        RealmModel realm = realmManager.getRealmByName(realmName);
        if (realm == null) {
            throw new NotAuthorizedException("Unknown realm in token");
        }
        session.getContext().setRealm(realm);

        AppAuthManager.BearerTokenAuthenticator authenticator = new AppAuthManager.BearerTokenAuthenticator(session)
                .setRealm(realm)
                .setConnection(session.getContext().getConnection())
                .setHeaders(headers);
        if (isAudienceCheckEnabled()) {
            authenticator.setAudience(AdminApiAudienceMapper.getAdminApiAudience(session, realm));
        }

        AuthenticationManager.AuthResult authResult = authenticator.authenticate();
        if (authResult == null) {
            LOG.debug("Token not valid");
            throw new NotAuthorizedException("Bearer");
        }

        if (isAudienceCheckEnabled() && !TokenUtil.hasScope(authResult.token().getScope(), Constants.KEYCLOAK_ADMIN_API_SCOPE)) {
            LOG.debug("Token is missing the required admin API scope");
            throw new NotAuthorizedException("Bearer");
        }

        session.getContext().setBearerToken(authResult.token());

        AdminAuth result = new AdminAuth(realm, authResult.token(), authResult.user(), authResult.client());
        session.setAttribute(ADMIN_AUTH_KEY, result);
        return result;
    }

    private static boolean isAudienceCheckEnabled() {
        return Config.scope("admin").getBoolean("audienceCheckEnabled", true);
    }
}
