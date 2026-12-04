# Builds, assinatura e releases Android

O workflow `Android APK and AAB Build` gera APK e AAB de debug em pushes, pull requests e execuções manuais, sem precisar de secrets de assinatura de release. Os arquivos usam a chave de debug do Android e podem ser baixados na seção **Artifacts** da execução.

O workflow `Signed APK + AAB Release Pipeline` gera APK e AAB de release assinados pelo GitHub Actions. A chave privada não deve ser versionada nem incluída em artifacts.

## Secrets obrigatórios

Cadastre estes quatro **Repository secrets** no repositório `erikraft/ErikrafT-Multi-tool-App`:

| Secret | Valor |
| --- | --- |
| `KEYSTORE_FILE` | Arquivo keystore codificado em Base64, em uma única linha. |
| `KEYSTORE_PASSWORD` | Senha do keystore. |
| `KEY_ALIAS` | Alias da chave de assinatura dentro do keystore. |
| `KEY_PASSWORD` | Senha da chave do alias. |

Caminho no GitHub: **Settings → Secrets and variables → Actions → Repository secrets → New repository secret**.

Não é necessário cadastrar GitHub Actions Variables para este workflow. `KEYSTORE_PATH` é criado automaticamente no diretório temporário do runner durante a execução.

## Gerar um keystore novo no Linux

Use JDK 17 ou superior. O comando solicita as senhas de forma interativa:

```bash
keytool -genkeypair -v \
  -keystore ErikrafT-Multi-tool-release.jks \
  -storetype JKS \
  -alias erikraft-multitool \
  -keyalg RSA \
  -keysize 4096 \
  -validity 10000
```

Converta o arquivo para Base64:

```bash
base64 -w 0 ErikrafT-Multi-tool-release.jks > ErikrafT-Multi-tool-release.jks.base64
```

Abra o arquivo `ErikrafT-Multi-tool-release.jks.base64` localmente e copie todo o conteúdo para o secret `KEYSTORE_FILE`. Use o alias informado no comando como valor de `KEY_ALIAS`, e cadastre as duas senhas nos secrets correspondentes.

O keystore e sua cópia de segurança devem ser guardados em local privado e seguro. **Não perca essa chave:** futuras atualizações de `com.erikraft.tool` precisam ser assinadas com a mesma chave, salvo uma migração de assinatura suportada pela plataforma. O novo ID `com.erikraft.tool` é um pacote Android separado de versões antigas instaladas como `com.erikraft.tool`; Android não transfere automaticamente os dados privados entre esses pacotes.

O `.gitignore` do projeto exclui arquivos `.jks` e `.keystore`; o arquivo Base64 também deve permanecer fora do Git e ser apagado da máquina de trabalho depois de cadastrar o secret, se não precisar mais dele.

## Usar uma chave existente

Também é possível usar um keystore JKS/PKCS12 já existente. Nesse caso, `KEYSTORE_FILE` deve conter o Base64 do arquivo original, e os demais secrets devem corresponder exatamente ao store password, alias e key password. Secrets cadastrados em outro repositório **não ficam automaticamente disponíveis** neste projeto; é necessário cadastrá-los aqui também.

## Executar o workflow

O arquivo `.github/workflows/release.yml` tem dois modos:

- **Execução manual:** abra **Actions → Signed APK + AAB Release Pipeline → Run workflow**. O workflow valida, testa, compila e envia APK/AAB assinados como um artifact chamado `ErikrafT-Multi-tool-release`.
- **Release por tag:** envie uma tag cujo nome comece com `v`, por exemplo `v2.7.1`. O workflow executa os mesmos testes e builds, publica uma GitHub Release e anexa o APK e o AAB assinados.

Antes de criar uma tag, confira se `versionCode` e `versionName` em `app/build.gradle.kts` foram atualizados corretamente. O workflow não altera automaticamente a versão do aplicativo.

## O que o workflow valida

1. JDK 17 e Android SDK 36 / Build Tools 36.0.0.
2. Testes unitários e Android lint.
3. Presença e validade do keystore, senha e alias.
4. Build das tarefas `assembleRelease` e `bundleRelease`.
5. Assinatura do APK com `apksigner` e do AAB com `jarsigner`.
6. Upload dos dois arquivos como artifact; em tags `v*`, anexação à GitHub Release.

Se os secrets não estiverem cadastrados ou estiverem incorretos, a execução falhará antes de publicar os artefatos. O keystore decodificado é mantido apenas no diretório temporário do runner e removido ao final do job.
