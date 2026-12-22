package co.za.kasihub.messaging;

import co.za.kasihub.Domain.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(
        name = "message_receipts",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uq_message_receipts_message_recipient",
                        columnNames = {"message_id", "recipient_id"}
                )
        },
        indexes = {
                @Index(name = "idx_message_receipts_recipient_unread", columnList = "recipient_id, read_at"),
                @Index(name = "idx_message_receipts_message_id", columnList = "message_id")
        }
)
@Getter
@Setter
public class MessageReceipt {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "message_id", referencedColumnName = "id", nullable = false)
    private Message message;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipient_id", referencedColumnName = "user_id", nullable = false)
    private User recipient;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "read_at")
    private Instant readAt;
}
