# EstudioAudio V2 — voz local com aliases

Status da implementação: `IMPLEMENTED_UNTESTED`.

`claim_allowed=false`: esta V2 ainda não é evidência de identidade, parentesco, ancestralidade, diagnóstico ou biometria.

## Escopo

A tela V2 foi adicionada sem remover ou alterar a V1:

- A e B são aliases locais; o app não exibe nomes, laudos ou parentesco.
- B pode chegar pelo Compartilhar do WhatsApp como `content://`, inclusive quando o provedor entrega áudio Opus decodificável pelo Android.
- A pode ser importada ou gravada pelo microfone apenas em memória.
- O áudio original não é salvo pelo fluxo V2, não é enviado à rede e é limpo ao trocar, limpar ou destruir a tela.
- A comparação produz descritores acústicos descritivos: RMS/dBFS relativo, pico, cruzamento por zero e distância espectral.
- Não há classificação de locutor, score de identidade, inferência de parentesco nem associação automática com dados genéticos.
- A calibração gráfica reutiliza o motor relativo existente, usa o cache temporariamente e apaga o arquivo CFR ao terminar.
- O gráfico mostra waveforms reduzidas e o perfil relativo de calibração; não representa SPL absoluto.

A anonimização aqui é uma minimização/pseudonimização dentro do app. O Android, o WhatsApp, o seletor de arquivos e o provedor de conteúdo podem manter seus próprios registros fora desta tela. Para anonimização forte, a fonte teria de ser previamente desidentificada e a cadeia externa também controlada.

## Contato corporal

O modo opcional de contato lê somente microvariação relativa do acelerômetro durante a gravação. Ele não mede diretamente pregas vocais, fluxo de ar, ressonância óssea ou vibração laríngea e não foi validado como instrumento biométrico.

Não pressionar a garganta, não introduzir o telefone na boca ou no ouvido, não bloquear a respiração e interromper ao primeiro desconforto. Telefones com transmissão por condução óssea/finger contact podem transportar vibração por contato, mas isso é uma propriedade física do dispositivo e não transforma o acelerômetro do telefone em um sensor clínico de voz. Para investigar esse sinal, usar contato leve e seguro, com controles separados de ar, superfície e movimento.

## Gates de evidência

Ainda devem ser executados no branch:

1. build Android e lint/compilação do módulo Java;
2. teste em aparelho real com microfone permitido e sem permissão;
3. fixture Opus do WhatsApp, com duração curta e longa, mono/estéreo e falha controlada;
4. verificação de que nenhum arquivo de áudio é criado pelo fluxo V2;
5. verificação de limpeza após Limpar, troca de amostra, rotação/fechamento e erro de decodificação;
6. calibração com alto-falante interno, sem fones, confirmando que o resultado continua relativo;
7. controles negativos: gravações da mesma pessoa em distância/volume diferentes e gravações de pessoas diferentes;
8. auditoria de que todos os textos permanecem `DESCRIPTIVE_ONLY` e `BIOMETRIA=NOT_VALIDATED`.

Resultado de build, CI, teste físico e medição continuam `TOKEN_VAZIO` até serem observados e registrados com receipt.
