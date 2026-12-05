package com.example.marketplace_backend.trade;

import java.time.Instant;
import jakarta.persistence.*;

@Entity @Table(name="trade_status_history")
public class TradeStatusHistory {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
    @Column(nullable=false,updatable=false) Long tradeId;
    @Enumerated(EnumType.STRING) @Column(updatable=false,length=24) Trade.Status fromStatus;
    @Enumerated(EnumType.STRING) @Column(nullable=false,updatable=false,length=24) Trade.Status toStatus;
    @Column(nullable=false,updatable=false) Long actorId;
    @Enumerated(EnumType.STRING) @Column(nullable=false,updatable=false,length=40) Trade.Reason reasonCode;
    @Column(nullable=false,updatable=false,length=255) String reason;
    @Column(nullable=false,updatable=false) Instant createdAt;
    protected TradeStatusHistory(){}
    TradeStatusHistory(Trade t,Trade.Status from,Long actor){
        tradeId=t.id;fromStatus=from;toStatus=t.status;actorId=actor;reasonCode=t.reasonCode;reason=t.reason;createdAt=t.updatedAt;
    }
    public Trade.Status getToStatus(){return toStatus;}
    public Trade.Reason getReasonCode(){return reasonCode;}
}
