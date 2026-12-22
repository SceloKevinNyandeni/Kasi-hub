package co.za.kasihub.messaging;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.socket.WebSocketHandler;

import java.security.Principal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StompAuthChannelInterceptorTest {

    @Mock
    private IMessagingService messagingService;

    @Mock
    private MessageChannel channel;

    @Mock
    private WebSocketHandler wsHandler;

    private StompAuthChannelInterceptor interceptor;
    private HttpSessionHandshakeInterceptor handshakeInterceptor;

    private UUID userA;
    private UUID userB;
    private UUID conversationId;

    @BeforeEach
    void setUp() {
        interceptor = new StompAuthChannelInterceptor(messagingService);
        handshakeInterceptor = new HttpSessionHandshakeInterceptor();
        userA = UUID.randomUUID();
        userB = UUID.randomUUID();
        conversationId = UUID.randomUUID();
    }

    private Message<byte[]> buildFrame(StompCommand command, String destination, Principal principal) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        if (destination != null) {
            accessor.setDestination(destination);
        }
        if (principal != null) {
            accessor.setUser(principal);
        }
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    @Test
    void connect_rejectsUnauthenticatedAndAllowsValidUuidPrincipal() {
        Message<byte[]> unauthenticated = buildFrame(StompCommand.CONNECT, null, null);
        assertThatThrownBy(() -> interceptor.preSend(unauthenticated, channel))
                .isInstanceOf(AccessDeniedException.class);

        Principal valid = () -> userA.toString();
        Message<byte[]> authenticated = buildFrame(StompCommand.CONNECT, null, valid);
        assertThat(interceptor.preSend(authenticated, channel)).isSameAs(authenticated);
    }

    @Test
    void subscribe_allowsUserQueuesAndParticipantTopicsOnly() {
        Principal principalA = () -> userA.toString();
        Principal principalB = () -> userB.toString();

        // Private user queues allowed for authenticated users
        assertThat(interceptor.preSend(buildFrame(StompCommand.SUBSCRIBE, "/user/queue/messages", principalA), channel))
                .isNotNull();
        assertThat(interceptor.preSend(buildFrame(StompCommand.SUBSCRIBE, "/user/queue/receipts", principalA), channel))
                .isNotNull();
        assertThat(interceptor.preSend(buildFrame(StompCommand.SUBSCRIBE, "/user/queue/unread", principalA), channel))
                .isNotNull();
        assertThat(interceptor.preSend(buildFrame(StompCommand.SUBSCRIBE, "/user/queue/typing", principalA), channel))
                .isNotNull();

        // Participant allowed on conversation topic
        when(messagingService.isParticipant(conversationId, userA)).thenReturn(true);
        assertThat(interceptor.preSend(
                buildFrame(StompCommand.SUBSCRIBE, "/topic/conversations/" + conversationId, principalA),
                channel
        )).isNotNull();

        // Non-participant denied on conversation topic
        when(messagingService.isParticipant(conversationId, userB)).thenReturn(false);
        assertThatThrownBy(() -> interceptor.preSend(
                buildFrame(StompCommand.SUBSCRIBE, "/topic/conversations/" + conversationId, principalB),
                channel
        )).isInstanceOf(AccessDeniedException.class);

        // Arbitrary destinations denied
        assertThatThrownBy(() -> interceptor.preSend(
                buildFrame(StompCommand.SUBSCRIBE, "/topic/admin-events", principalA),
                channel
        )).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void send_enforcesParticipantMembership() {
        Principal principalA = () -> userA.toString();
        Principal principalB = () -> userB.toString();

        when(messagingService.isParticipant(conversationId, userA)).thenReturn(true);
        when(messagingService.isParticipant(conversationId, userB)).thenReturn(false);

        assertThat(interceptor.preSend(
                buildFrame(StompCommand.SEND, "/app/conversations/" + conversationId + "/send", principalA),
                channel
        )).isNotNull();
        assertThat(interceptor.preSend(
                buildFrame(StompCommand.SEND, "/app/conversations/" + conversationId + "/typing", principalA),
                channel
        )).isNotNull();

        assertThatThrownBy(() -> interceptor.preSend(
                buildFrame(StompCommand.SEND, "/app/conversations/" + conversationId + "/send", principalB),
                channel
        )).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void handshakeInterceptor_rejectsUnauthenticatedAndAcceptsSessionSecurityContext() {
        MockHttpServletRequest unauthReq = new MockHttpServletRequest("GET", "/ws");
        MockHttpServletResponse unauthRes = new MockHttpServletResponse();
        Map<String, Object> attrs = new HashMap<>();

        boolean allowedUnauth = handshakeInterceptor.beforeHandshake(
                new ServletServerHttpRequest(unauthReq),
                new ServletServerHttpResponse(unauthRes),
                wsHandler,
                attrs
        );
        assertThat(allowedUnauth).isFalse();
        assertThat(unauthRes.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED.value());

        MockHttpServletRequest authReq = new MockHttpServletRequest("GET", "/ws");
        MockHttpSession session = new MockHttpSession();
        SecurityContext ctx = new SecurityContextImpl(
                UsernamePasswordAuthenticationToken.authenticated(
                        userA.toString(),
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))
                )
        );
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, ctx);
        authReq.setSession(session);

        MockHttpServletResponse authRes = new MockHttpServletResponse();
        Map<String, Object> authAttrs = new HashMap<>();

        boolean allowedAuth = handshakeInterceptor.beforeHandshake(
                new ServletServerHttpRequest(authReq),
                new ServletServerHttpResponse(authRes),
                wsHandler,
                authAttrs
        );
        assertThat(allowedAuth).isTrue();
        assertThat(authAttrs.get(HttpSessionHandshakeInterceptor.ATTR_AUTHENTICATED_PRINCIPAL))
                .isInstanceOf(Principal.class);
    }
}
