/**
 * Interface pública do creditorrequest para a assessoria: a conversa de uma contestação na ficha interna, a resposta, a
 * juntada de documento como evidência e a fila "Mensagens dos credores". Nenhum módulo depende dela hoje (a web do próprio
 * módulo atende a tela); a subinterface {@code creditor} serve ao portal do credor.
 */
@NamedInterface("usecases")
package br.com.gestorcobranca.creditorrequest.application.port.in;

import org.springframework.modulith.NamedInterface;
