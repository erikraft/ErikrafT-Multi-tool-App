# Laboratório de segurança (NFC, MitM, injeção web)

Este fork do ErikrafT Multi-tool recebeu as funcionalidades do protótipo
React Native `ErikrafT-Multi-tool-App` portadas para o app Android nativo em
Kotlin/Compose que já existia em `ErikrafT-Multi-tool-App/`.

> Aplica-se à versão **2.9** (`versionCode 29`).

O destino já era um repositório Git diferente (fork do Dolphy), portanto a
migração **não substituiu** a árvore Kotlin. As funcionalidades foram
implementadas como módulos nativos novos, preservando o histórico e as
ferramentas existentes.

## Mapa dos arquivos

| Recurso | Arquivos principais |
| --- | --- |
| Cofre de cartões,hex manual e terminal virtual | `app/src/main/java/com/erikraft/tool/lab/CardLabStore.kt`, `CardApduEngine.kt`, `NfcCardLabScreen.kt` |
| HCE de transporte/EMV | `app/src/main/java/com/erikraft/tool/nfc/NfcType4HostApduService.kt`, `app/src/main/res/xml/nfc_type4_apdu_service.xml` |
| MitM HTTP/HTTPS | `app/src/main/java/com/erikraft/tool/mitm/MitmModels.kt`, `MitmStore.kt`, `MitmProxyEngine.kt`, `MitmLabScreen.kt` |
| CA local e leaf por host | `app/src/main/java/com/erikraft/tool/crypto/LabCertificateAuthority.kt`, `Der.kt` |
| SQLi/XSS | `app/src/main/java/com/erikraft/tool/inject/WebInjectionEngine.kt`, `WebInjectorScreen.kt` |
| Navegação e catálogo | `app/src/main/java/com/erikraft/tool/MainActivity.kt`, `FunctionCatalog.kt`, `nfc/ui/NfcToolsScreen.kt` |
| Textos | `app/src/main/res/values/strings.xml`, `values-pt-rBR/strings.xml` |
| Testes | `app/src/test/java/com/erikraft/tool/crypto/LabCertificateAuthorityTest.kt`, `lab/CardApduEngineTest.kt` |

## Comandos de migração/backup

Se precisar reproduzir o processo em outra máquina, preserve o repositório
existente antes de aplicar o patch:

```bash
cd ~/Documentos/GitHub/ErikrafT-Multi-tool-App
git status --short
git switch -c security-lab
# aplique aqui o patch/commit com os arquivos da tabela acima
```

Para guardar uma cópia do estado anterior:

```bash
git archive --format=tar.gz -o ../ErikrafT-Multi-tool-App-before-security-lab.tar.gz HEAD
```

Não copie a árvore React Native por cima deste repositório: ela usaria outro
`applicationId`, outro runtime (Metro/Node) e apagaria as ferramentas Kotlin.

## Build e instalação

Requisitos: JDK 17, Android SDK 36, Gradle wrapper do repositório.

```bash
cd ~/Documentos/GitHub/ErikrafT-Multi-tool-App
export JAVA_HOME=/caminho/para/jdk-17
export PATH="$JAVA_HOME/bin:$PATH"

./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

O APK de debug fica em `app/build/outputs/apk/debug/app-debug.apk`.

## Como usar

### NFC Card Lab

1. Abra **Other → NFC Card Lab** ou **NFC Tools → NFC Card Lab**.
2. **Add card manually** cria um perfil com UID, ATQA, SAK, blocos de setor e,
   para EMV, PAN/validade/titular/AID.
3. **Import last read** converte a última leitura do histórico NFC em um card.
4. **Emulate** marca o card como ativo no serviço HCE. Um leitor real envia
   SELECT PPSE/AID e recebe as respostas APDU do `CardApduEngine`.
5. **Simulate payment** abre o terminal virtual, monta a transcrição APDU e
   aprova/nega o valor simulado. O saldo não é alterado e nenhum adquirente é
   contatado.

### MitM Lab

1. Abra **Other → MitM Lab** e toque em **Start** (porta padrão 8888).
2. Exporte `erikraft-mitm-ca.crt` e instale como certificado de usuário no
   cliente de teste.
3. Configure o cliente para usar o IP do celular e a porta 8888 como proxy HTTP.
4. Fluxos aparecem em **Flows**. Toque para ver headers e corpos.
5. Ative **Intercept every request** (ou uma regra com *Hold matching
   requests*) para editar método, caminho, headers e corpo antes de
   **Forward**; **Drop** devolve 403.
6. Regras podem adicionar/remover headers e substituir texto no corpo.

O proxy termina TLS com a CA local. Certificate pinning, trust config por app e
mTLS continuam bloqueando a interceptação.

### Web Injector

1. Abra **Other → Web Injector**.
2. Informe URL, parâmetro, método GET/POST e, se necessário, Cookie.
3. **Test SQLi** testa erros de sintaxe, OR/UNION, boolean e time-based opcional.
4. **Test XSS** testa reflexão crua/codificada, contexto HTML e CSP.
5. O relatório mostra payload, status, tempo, tamanho, reflexão, evidências e
   trecho da resposta.

Use somente em alvos seus ou com autorização escrita. O resultado é evidência
de resposta, não prova de exploração.

### Certificados

**Other → Certificate Tools** gera X.509 autoassinado com exportação `.crt`,
`.key`, `.p12` (com senha opcional) e README. O MitM Lab usa uma CA própria,
persistida em `files/mitm-ca`; o certificado exportado é a raiz a instalar no
cliente.

## Limitações conhecidas

- HCE não clona UID físico, credenciais seguras ou criptogramas reais. Os
  cartões do laboratório são sintéticos e terminais reais os rejeitam.
- O proxy roda no processo do app; mantenha a tela aberta durante capturas
  longas.
- HTTPS só é legível se o cliente confiar na CA exportada. Apps com pinning
  não são interceptáveis.
- O injetor depende das respostas do servidor; WAF, CSP e rate limit podem
  esconder um problema.
- Testes de unidade não substituem validação em tag/leitor, rede ou aparelho
  real.
