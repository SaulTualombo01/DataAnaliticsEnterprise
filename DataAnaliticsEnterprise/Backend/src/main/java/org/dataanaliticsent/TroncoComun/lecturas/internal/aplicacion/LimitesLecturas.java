package org.dataanaliticsent.TroncoComun.lecturas.internal.aplicacion;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@ConditionalOnProperty(name="tic.reads.enabled", havingValue="true")
@Component
@ConfigurationProperties("tic.reads")
public class LimitesLecturas {
    /** D1 (12/12/2026): maxReceiptsPerProject cuenta solo los recibos de las últimas 24 h; los recibos no se borran. */
    public static final java.time.Duration VENTANA_RECIBOS=java.time.Duration.ofHours(24);
    private int maxRows=10000,maxBytes=10485760,maxTimeoutMs=60000,maxReceiptsPerProject=1000,maxConcurrent=2;
    private static int bound(int v,int low,int high){if(v<low||v>high)throw new IllegalArgumentException("Límite de lectura no admitido");return v;}
    public int getMaxRows(){return maxRows;}public void setMaxRows(int n){maxRows=bound(n,1,10000);}
    public int getMaxBytes(){return maxBytes;}public void setMaxBytes(int n){maxBytes=bound(n,2,10485760);}
    public int getMaxTimeoutMs(){return maxTimeoutMs;}public void setMaxTimeoutMs(int n){maxTimeoutMs=bound(n,1,60000);}
    public int getMaxReceiptsPerProject(){return maxReceiptsPerProject;}public void setMaxReceiptsPerProject(int n){maxReceiptsPerProject=bound(n,1,10000);}
    public int getMaxConcurrent(){return maxConcurrent;}public void setMaxConcurrent(int n){maxConcurrent=bound(n,1,2);}
}
