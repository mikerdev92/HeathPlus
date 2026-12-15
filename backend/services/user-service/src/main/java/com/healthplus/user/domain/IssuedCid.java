package com.healthplus.user.domain;

import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.EnumType;
import javax.persistence.Enumerated;
import javax.persistence.Id;
import javax.persistence.Table;
import javax.persistence.Version;

import java.time.Instant;

/** A CID handed out by the operator. A user can register only with an AVAILABLE CID, once. */
@Entity
@Table(name = "issued_cids")
public class IssuedCid {

    public enum Status { AVAILABLE, REGISTERED, REVOKED }

    @Id
    @Column(length = 32)
    private String cid;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.AVAILABLE;

    @Column(name = "issued_at", nullable = false)
    private Instant issuedAt = Instant.now();

    @Column(name = "registered_at")
    private Instant registeredAt;

    @Column(name = "user_id")
    private Long userId;

    @Version
    private long version;

    protected IssuedCid() {
    }

    public IssuedCid(String cid) {
        this.cid = cid;
    }

    public void markRegistered(long userId) {
        this.status = Status.REGISTERED;
        this.userId = userId;
        this.registeredAt = Instant.now();
    }

    /** Admin: AVAILABLE ↔ REVOKED for CIDs nobody registered with. */
    public void setStatus(Status status) {
        this.status = status;
    }

    public String getCid() { return cid; }
    public Status getStatus() { return status; }
    public Instant getIssuedAt() { return issuedAt; }
    public Instant getRegisteredAt() { return registeredAt; }
    public Long getUserId() { return userId; }
}
