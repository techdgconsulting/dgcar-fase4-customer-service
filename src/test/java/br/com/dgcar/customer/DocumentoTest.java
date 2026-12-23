package br.com.dgcar.customer;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class DocumentoTest {
 @Test void validaCpfECnpj() {
  assertEquals("52998224725",Documento.validar("529.982.247-25"));
  assertEquals("11222333000181",Documento.validar("11.222.333/0001-81"));
  for(String invalido:java.util.List.of("11111111111","52998224724","11222333000180","123","abc52998224725","11111111111111"))
   assertThrows(IllegalArgumentException.class,()->Documento.validar(invalido));
  assertThrows(IllegalArgumentException.class,()->Documento.validar(null));
 }
}
