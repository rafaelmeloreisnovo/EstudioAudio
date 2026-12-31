# EstudioAudio V2 — privacy gate

Status: `IMPLEMENTED_UNTESTED`. `claim_allowed=false`.

## O que o gate garante

A V2 não contém uma rota de exportação externa nem uma integração de IA. O
`PrivacyGate` registra o contrato para qualquer integração futura:

- áudio bruto, dados genéticos brutos, templates de voz/face, localização ou
  identificadores diretos: `BLOCKED_HIGH_RISK`;
- imagem médica ou alegação diagnóstica: `MEDICAL_REVIEW_REQUIRED`;
- somente estatística agregada sem identificadores: `ALLOW_LOCAL_AGGREGATE`;
- texto incerto ou que contenha termos de identificação: bloqueio ou revisão.

O pré-processamento textual é apenas heurístico e não prova anonimização. Em caso
de dúvida, o sistema deve bloquear.

## Segurança do código

R8/obfuscação pode reduzir engenharia reversa casual, mas o gate autoral atual
não permite ativá-lo no caminho canônico. Mesmo quando permitido, isso não
torna um APK impossível de analisar. A proteção principal é arquitetural:

- nenhum segredo, chave de paciente ou mapa de identidade no APK;
- áudio temporário somente em RAM;
- nenhum caminho de exportação de áudio na V2;
- limpeza de buffers e cancelamento de calibração;
- o caminho canônico preserva o gate autoral que rejeita R8/minificação nesta etapa;
- resultado local marcado como descritivo, não biométrico e não diagnóstico.

A ativação de uma variante otimizada exigiria uma decisão separada do produtor,
revisão do gate autoral e build Android próprio. Não há claim de segurança
absoluta, anonimização perfeita ou conformidade regulatória automática.

## Saúde e imagens

Relatórios e imagens médicas podem conter identificadores fora dos campos
óbvios, inclusive em metadados, overlays, texto queimado na imagem e na própria
anatomia. Remover o nome do arquivo não basta. O uso clínico exige finalidade,
consentimento/base legal, revisão humana, segurança e avaliação regulatória.

O EstudioAudio V2 não recebe tomografia, radiografia, DICOM ou genoma e não faz
diagnóstico. Dados de saúde, voz e genética de terceiros não devem ser enviados
para uma futura IA sem autorização adequada e análise de impacto.
