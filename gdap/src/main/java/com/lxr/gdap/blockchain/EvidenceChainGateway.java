package com.lxr.gdap.blockchain;

import java.util.List;

/**
 * Abstraction over blockchain evidence anchoring and verification backends.
 */
public interface EvidenceChainGateway {

    /**
     * Anchor a published template version SHA-256 digest onto the blockchain.
     */
    AnchorResult anchorTemplate(AnchorRequest request);

    /**
     * Query on-chain template version evidence by organization ID, template code, and version number.
     */
    ChainEvidenceDTO queryTemplateEvidence(Long orgId, String templateCode, Integer versionNo);

    /**
     * Anchor a final signed contract or amendment SHA-256 digest onto the blockchain and return receipt details.
     */
    AnchorResult anchorEvidence(AnchorRequest request);

    /**
     * Query on-chain evidence record by globally unique evidence ID.
     */
    ChainEvidenceDTO queryEvidenceById(String evidenceId);

    /**
     * Query latest on-chain evidence record by business contract number.
     */
    ChainEvidenceDTO queryEvidenceByContractNo(String contractNo);

    /**
     * Query full append-only evidence history for a contract number ordered chronologically.
     */
    List<ChainEvidenceDTO> queryContractHistory(String contractNo);

    /**
     * Query on-chain evidence record by SHA-256 file hash.
     */
    ChainEvidenceDTO queryEvidenceByFileHash(String fileHash);

    /**
     * Return explicit chain mode identifier such as LOCAL or FISCO.
     */
    String getChainMode();
}
