package com.makar.leshy.ai;

/** Encounter-local budget. Debug bypasses soft limits, not spatial/safety validation. */
public final class ParanormalBudget {
    private int used;
    private long next;
    public boolean available(long now,int limit,boolean manual) {
        return manual || (used<limit && now>=next);
    }
    public void consume(long now,int cooldownTicks) { used++; next=now+Math.max(1,cooldownTicks); }
    public void reject(long now) { next=Math.max(next,now+60); }
    public String status(long now) { return "abilities="+used+" cooldownTicks="+Math.max(0,next-now); }
}
