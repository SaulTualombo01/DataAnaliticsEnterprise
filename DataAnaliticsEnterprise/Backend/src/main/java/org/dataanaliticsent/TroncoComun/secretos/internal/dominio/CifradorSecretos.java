package org.dataanaliticsent.TroncoComun.secretos.internal.dominio;
import java.util.UUID;
import org.dataanaliticsent.TroncoComun.secretos.CredencialConexion;
import org.dataanaliticsent.TroncoComun.secretos.SecretosApi.DestinoConexion;
import org.dataanaliticsent.TroncoComun.secretos.internal.dominio.RepositorioSecretos.Cifrado;
public interface CifradorSecretos {
    record Vinculo(UUID id,UUID project,UUID source,long revision,DestinoConexion destino) { }
    Cifrado cifrar(Vinculo vinculo,CredencialConexion material);
    CredencialConexion abrir(Vinculo vinculo,Cifrado cifrado);
}
