package org.dataanaliticsent.Catalogo.internal.dominio;
import org.dataanaliticsent.TroncoComun.secretos.SecretosApi.DestinoConexion;
/** Exige que el destino figure en la lista del operador para el motor de la fuente. */
public interface PoliticaConexionFuentes {void exigir(FuenteDatos.Tipo motor,DestinoConexion destino);}
