// SPDX-License-Identifier: Apache-2.0
pragma solidity ^0.6.10;
pragma experimental ABIEncoderV2;

import "./RoleAccessControl.sol";
import "./ContractEvidenceStorage.sol";

/**
 * @title ContractEvidenceService
 * @notice Business logic contract for anchoring and verifying template versions and append-only labor contract evidence.
 * @dev DEPLOYMENT REQUIREMENT: Deploy ContractEvidenceStorage first, deploy ContractEvidenceService
 *      with storageAddress, then call storage.setLogicContract(address(this)) as owner.
 */
contract ContractEvidenceService is RoleAccessControl {
    ContractEvidenceStorage private _storage;

    event TemplateAnchored(
        uint256 indexed orgId,
        address indexed submitter,
        string evidenceId,
        string templateCode,
        uint256 versionNo,
        string fileHash,
        uint256 anchoredTimestamp
    );

    event EvidenceAnchored(
        string indexed contractNoHash,
        uint256 indexed orgId,
        address indexed submitter,
        string evidenceId,
        string contractNo,
        string fileHash,
        uint256 versionNo,
        string recordType,
        string prevEvidenceId,
        uint256 anchoredTimestamp
    );

    /** Bind this service contract to a deployed ContractEvidenceStorage contract. */
    constructor(address storageAddress) public {
        require(storageAddress != address(0), "ContractEvidenceService: zero storage address");
        _storage = ContractEvidenceStorage(storageAddress);
    }

    /** Return the linked ContractEvidenceStorage address. */
    function storageAddress() external view returns (address) {
        return address(_storage);
    }

    /** Anchor an immutable published template version SHA-256 hash on chain. */
    function anchorTemplate(
        string memory evidenceId,
        uint256 orgId,
        string memory templateCode,
        uint256 versionNo,
        string memory fileHash,
        string memory signerSummary
    ) external onlyOperator returns (bool) {
        bool saved = _storage.saveTemplateEvidence(
            evidenceId,
            orgId,
            templateCode,
            versionNo,
            fileHash,
            signerSummary,
            msg.sender
        );
        require(saved, "ContractEvidenceService: save template evidence failed");

        emit TemplateAnchored(
            orgId,
            msg.sender,
            evidenceId,
            templateCode,
            versionNo,
            fileHash,
            block.timestamp
        );
        return true;
    }

    /** Read anchored template version evidence by organization, template code, and version number. */
    function getTemplateEvidence(
        uint256 orgId,
        string memory templateCode,
        uint256 versionNo
    ) external view returns (ContractEvidenceStorage.TemplateEvidenceRecord memory) {
        return _storage.getTemplateEvidence(orgId, templateCode, versionNo);
    }

    /** Anchor an immutable contract, amendment, or renewal evidence record on chain. */
    function anchorEvidence(
        ContractEvidenceStorage.ContractEvidenceInput memory input
    ) external onlyOperator returns (bool) {
        bool saved = _storage.saveEvidence(input, msg.sender);
        require(saved, "ContractEvidenceService: save evidence failed");

        emit EvidenceAnchored(
            input.contractNo,
            input.orgId,
            msg.sender,
            input.evidenceId,
            input.contractNo,
            input.fileHash,
            input.versionNo,
            input.recordType,
            input.prevEvidenceId,
            block.timestamp
        );
        return true;
    }

    /** Retrieve a contract evidence record by globally unique evidenceId. */
    function getEvidenceById(string memory evidenceId)
        external
        view
        returns (ContractEvidenceStorage.ContractEvidenceRecord memory)
    {
        return _storage.getEvidenceById(evidenceId);
    }

    /** Retrieve the latest contract evidence record by business contract number. */
    function getEvidence(string memory contractNo)
        external
        view
        returns (ContractEvidenceStorage.ContractEvidenceRecord memory)
    {
        return _storage.getEvidenceByContractNo(contractNo);
    }

    /** Return ordered append-only evidence ID history for a contract number. */
    function getContractEvidenceHistory(string memory contractNo)
        external
        view
        returns (string[] memory)
    {
        return _storage.getContractEvidenceHistory(contractNo);
    }

    /** Resolve contract evidenceId mapped from a lowercase SHA-256 file hash. */
    function getEvidenceIdByFileHash(string memory fileHash) external view returns (string memory) {
        return _storage.getEvidenceIdByFileHash(fileHash);
    }

    /** Retrieve contract evidence record directly by lowercase SHA-256 file hash. */
    function getEvidenceByFileHash(string memory fileHash)
        external
        view
        returns (ContractEvidenceStorage.ContractEvidenceRecord memory)
    {
        string memory evidenceId = _storage.getEvidenceIdByFileHash(fileHash);
        if (bytes(evidenceId).length == 0) {
            ContractEvidenceStorage.ContractEvidenceRecord memory emptyRecord;
            return emptyRecord;
        }
        return _storage.getEvidenceById(evidenceId);
    }

    /** Verify an uploaded file hash against the latest anchored evidence for a contract number. */
    function verifyEvidence(string memory contractNo, string memory uploadedFileHash)
        external
        view
        returns (bool exists, bool matched, string memory anchoredHash)
    {
        ContractEvidenceStorage.ContractEvidenceRecord memory rec = _storage.getEvidenceByContractNo(contractNo);
        if (!rec.exists) {
            return (false, false, "");
        }

        bool isMatch = keccak256(abi.encodePacked(rec.fileHash)) == keccak256(abi.encodePacked(uploadedFileHash));
        return (true, isMatch, rec.fileHash);
    }

    /** Verify an uploaded file hash against a specific anchored evidenceId record. */
    function verifyEvidenceById(string memory evidenceId, string memory uploadedFileHash)
        external
        view
        returns (bool exists, bool matched, string memory anchoredHash)
    {
        ContractEvidenceStorage.ContractEvidenceRecord memory rec = _storage.getEvidenceById(evidenceId);
        if (!rec.exists) {
            return (false, false, "");
        }

        bool isMatch = keccak256(abi.encodePacked(rec.fileHash)) == keccak256(abi.encodePacked(uploadedFileHash));
        return (true, isMatch, rec.fileHash);
    }

    /** Return total count of anchored contract and amendment evidence records. */
    function getTotalEvidenceCount() external view returns (uint256) {
        return _storage.totalCount();
    }

    /** Return total count of anchored template version evidence records. */
    function getTotalTemplateCount() external view returns (uint256) {
        return _storage.totalTemplateCount();
    }
}
