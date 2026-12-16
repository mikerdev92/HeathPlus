package com.healthplus.user.domain;

import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.EnumType;
import javax.persistence.Enumerated;
import javax.persistence.GeneratedValue;
import javax.persistence.GenerationType;
import javax.persistence.Id;
import javax.persistence.Table;
import javax.persistence.Version;

import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "user_profiles")
public class UserProfile {

    public enum Status { ACTIVE, DISABLED }

    public enum Gender { MALE, FEMALE }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Staff accounts only; app users have none. */
    @Column(unique = true, length = 320)
    private String email;

    /** Issued citizen/customer ID the app user registered with. */
    @Column(unique = true, length = 32)
    private String cid;

    @Column(name = "net_id", unique = true, length = 32)
    private String netId;

    @Column(length = 11)
    private String mobile;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private Gender gender;

    private LocalDate birthday;

    @Column(length = 100)
    private String job;

    @Column(name = "display_name", nullable = false, length = 100)
    private String displayName;

    /** BCP-47 language tag: "en" or "zh-CN". */
    @Column(nullable = false, length = 10)
    private String locale = "en";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Version
    private long version;

    protected UserProfile() {
    }

    public UserProfile(String email, String displayName, String locale) {
        this.email = email;
        this.displayName = displayName;
        if (locale != null) {
            this.locale = locale;
        }
    }

    /** App user registered with an issued CID. */
    public static UserProfile appUser(String cid, String netId, String displayName, String mobile, Gender gender,
                                      LocalDate birthday, String job, String locale) {
        var u = new UserProfile(null, displayName, locale);
        u.cid = cid;
        u.netId = netId;
        u.mobile = mobile;
        u.gender = gender;
        u.birthday = birthday;
        u.job = job;
        return u;
    }

    public Long getId() { return id; }
    public String getCid() { return cid; }
    public String getNetId() { return netId; }
    public void setNetId(String netId) { this.netId = netId; }
    public String getMobile() { return mobile; }
    public void setMobile(String mobile) { this.mobile = mobile; }
    public Gender getGender() { return gender; }
    public void setGender(Gender gender) { this.gender = gender; }
    public LocalDate getBirthday() { return birthday; }
    public void setBirthday(LocalDate birthday) { this.birthday = birthday; }
    public String getJob() { return job; }
    public void setJob(String job) { this.job = job; }
    public String getEmail() { return email; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getLocale() { return locale; }
    public void setLocale(String locale) { this.locale = locale; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public Instant getCreatedAt() { return createdAt; }
}
