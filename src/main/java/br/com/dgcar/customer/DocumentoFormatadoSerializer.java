package br.com.dgcar.customer;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import java.io.IOException;

/** Apresenta CPF e CNPJ no formato da resposta cadastral da Fase 3. */
public final class DocumentoFormatadoSerializer extends JsonSerializer<String> {
 @Override public void serialize(String valor,JsonGenerator out,SerializerProvider provider)throws IOException{
  if(valor.matches("[0-9]{11}"))out.writeString(valor.substring(0,3)+"."+valor.substring(3,6)+"."+valor.substring(6,9)+"-"+valor.substring(9));
  else if(valor.matches("[0-9]{14}"))out.writeString(valor.substring(0,2)+"."+valor.substring(2,5)+"."+valor.substring(5,8)+"/"+valor.substring(8,12)+"-"+valor.substring(12));
  else out.writeString(valor);
 }
}
