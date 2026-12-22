package co.za.kasihub.messaging;

import co.za.kasihub.Domain.Listing;
import co.za.kasihub.Domain.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(
        name = "conversations",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uq_conversations_customer_provider_listing",
                        columnNames = {"customer_id", "service_provider_id", "listing_id"}
                )
        },
        indexes = {
                @Index(name = "idx_conversations_customer_activity", columnList = "customer_id, last_message_at, created_at"),
                @Index(name = "idx_conversations_provider_activity", columnList = "service_provider_id, last_message_at, created_at"),
                @Index(name = "idx_conversations_listing_id", columnList = "listing_id")
        }
)
@Getter
@Setter
public class Conversation {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", referencedColumnName = "user_id", nullable = false)
    private User customer;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "service_provider_id", referencedColumnName = "user_id", nullable = false)
    private User serviceProvider;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "listing_id", referencedColumnName = "id")
    private Listing listing;

    @Column(name = "listing_title_snapshot", length = 150, nullable = false)
    private String listingTitleSnapshot;

    @Column(name = "listing_category_snapshot", length = 50)
    private String listingCategorySnapshot;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 20, nullable = false)
    private ConversationStatus status = ConversationStatus.ACTIVE;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "last_message_at")
    private Instant lastMessageAt;

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (this.createdAt == null) this.createdAt = now;
        if (this.updatedAt == null) this.updatedAt = now;
        if (this.status == null) this.status = ConversationStatus.ACTIVE;
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public boolean involvesUser(UUID userId) {
        if (userId == null) return false;
        return (customer != null && userId.equals(customer.getUserId()))
                || (serviceProvider != null && userId.equals(serviceProvider.getUserId()));
    }

    public UUID otherParticipantId(UUID actorId) {
        if (actorId == null) return null;
        if (customer != null && actorId.equals(customer.getUserId())) {
            return serviceProvider != null ? serviceProvider.getUserId() : null;
        }
        if (serviceProvider != null && actorId.equals(serviceProvider.getUserId())) {
            return customer != null ? customer.getUserId() : null;
        }
        return null;
    }
}
