package br.com.dgcar.customer;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class ContratoClienteTest {
 @Test void informaTipoDeDocumentoEStatusSemAlterarDados(){
  var cliente=new CustomerRepository.Cliente(1,"52998224725","Cliente",null,"cliente@example.invalid",null,CustomerRepository.Status.ATIVO,null,null,null,null);
  var json=new ObjectMapper().valueToTree(cliente);assertEquals("CPF",json.path("tipoDocumento").asText());assertEquals("ATIVO",json.path("statusCliente").asText());assertEquals("ATIVO",json.path("status").asText());assertEquals("529.982.247-25",json.path("documento").asText());assertEquals("52998224725",cliente.documento());
  var empresa=new CustomerRepository.Cliente(2,"11222333000181","Empresa",null,"empresa@example.invalid",null,CustomerRepository.Status.INATIVO,null,null,null,null);var jsonEmpresa=new ObjectMapper().valueToTree(empresa);assertEquals("CNPJ",jsonEmpresa.path("tipoDocumento").asText());assertEquals("11.222.333/0001-81",jsonEmpresa.path("documento").asText());
  var semDocumento=new CustomerRepository.Cliente(3,null,"Cliente",null,"cliente@example.invalid",null,CustomerRepository.Status.ATIVO,null,null,null,null);assertTrue(new ObjectMapper().valueToTree(semDocumento).path("tipoDocumento").isNull());
 }
}
