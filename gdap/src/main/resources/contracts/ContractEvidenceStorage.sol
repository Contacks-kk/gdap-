// SPDX-License-Identifier: Apache-2.0
pragma solidity ^0.6.10;
pragma experimental ABIEncoderV2;

import "./RoleAccessControl.sol";

/**
 * @title ContractEvidenceStorage
 * @notice Separated immutable storage for anchored template versions and append-only contract evidence history.
 *         Prevents overwriting any previously anchored evidenceId, template version key, or fileHash.
 * @dev DEPLOYMENT REQUIREMENT: After deploying ContractEvidenceStorage and ContractEvidenceService,
 *      the owner MUST invoke setLogicContract(address(ContractEvidenceService)) before anchoring.
 */
contract ContractEvidenceStorage is RoleAccessControl {
    struct TemplateEvidenceRecord {
        string evidenceId;
        uint256 orgId;
        string templateCode;
        uint256 versionNo;
        string fileHash;
        string signerSummary;
        uint256 anchoredTimestamp;
        address submitter;
        bool exists;
    }

    struct ContractEvidenceInput {
        string evidenceId;
        uint256 orgId;
        string contractNo;
        string templateCode;
        uint256 templateVersionNo;
        string templateHash;
        string fileHash;
        uint256 versionNo;
        string recordType;
        string prevEvidenceId;
        string signerSummary;
    }

    struct ContractEvidenceRecord {
        string evidenceId;
        uint256 orgId;
        string contractNo;
        string templateCode;
        uint256 templateVersionNo;
        string templateHash;
        string fileHash;
        uint256 versionNo;
        string recordType;
        string prevEvidenceId;
        string signerSummary;
        uint256 anchoredTimestamp;
        address submitter;
        bool exists;
    }

    address private _logicContract;

    mapping(bytes32 => TemplateEvidenceRecord) private _templateByKey;
    mapping(string => bytes32) private _templateKeyByEvidenceId;
    mapping(string => bytes32) private _templateKeyByFileHash;
    uint256 private _totalTemplateCount;

    mapping(string => ContractEvidenceRecord) private _evidenceById;
    mapping(string => string[]) private _evidenceIdsByContractNo;
    mapping(string => string) private _latestEvidenceIdByContractNo;
    mapping(string => string) private _evidenceIdByFileHash;
    uint256 private _totalCount;

    event LogicContractUpdated(address indexed previousLogic, address indexed newLogic);

    modifier onlyLogicOrOwner() {
        require(
            msg.sender == _logicContract || msg.sender == owner(),
            "ContractEvidenceStorage: unauthorized caller"
        );
        _;
    }

    /** Set the authorized ContractEvidenceService logic contract address. */
    function setLogicContract(address logicAddress) external onlyOwner {
        require(logicAddress != address(0), "ContractEvidenceStorage: zero logic address");
        address prev = _logicContract;
        _logicContract = logicAddress;
        emit LogicContractUpdated(prev, logicAddress);
    }

    /** Return the current authorized logic contract address. */
    function getLogicContract() external view returns (address) {
        return _logicContract;
    }

    /** Persist an immutable published template version hash record. */
    function saveTemplateEvidence(
        string memory evidenceId,
        uint256 orgId,
        string memory templateCode,
        uint256 versionNo,
        string memory fileHash,
        string memory signerSummary,
        address submitter
    ) external onlyLogicOrOwner returns (bool) {
        require(bytes(evidenceId).length > 0, "ContractEvidenceStorage: empty evidenceId");
        require(orgId > 0, "ContractEvidenceStorage: invalid orgId");
        require(bytes(templateCode).length > 0, "ContractEvidenceStorage: empty templateCode");
        require(versionNo > 0, "ContractEvidenceStorage: invalid template versionNo");
        require(_isLowerHexSha256(fileHash), "ContractEvidenceStorage: invalid lowercase SHA-256 hex");

        // Enforce uniqueness across template key, global evidenceId, and fileHash
        bytes32 templateKey = _buildTemplateKey(orgId, templateCode, versionNo);
        require(!_templateByKey[templateKey].exists, "ContractEvidenceStorage: template version already anchored");
        require(
            _templateKeyByEvidenceId[evidenceId] == bytes32(0) && !_evidenceById[evidenceId].exists,
            "ContractEvidenceStorage: evidenceId duplicate"
        );
        require(
            _templateKeyByFileHash[fileHash] == bytes32(0) && bytes(_evidenceIdByFileHash[fileHash]).length == 0,
            "ContractEvidenceStorage: fileHash already anchored"
        );

        TemplateEvidenceRecord storage rec = _templateByKey[templateKey];
        rec.evidenceId        = evidenceId;
        rec.orgId             = orgId;
        rec.templateCode      = templateCode;
        rec.versionNo         = versionNo;
        rec.fileHash          = fileHash;
        rec.signerSummary     = signerSummary;
        rec.anchoredTimestamp = block.timestamp;
        rec.submitter         = submitter;
        rec.exists            = true;

        _templateKeyByEvidenceId[evidenceId] = templateKey;
        _templateKeyByFileHash[fileHash]     = templateKey;
        _totalTemplateCount += 1;
        return true;
    }

    /** Append an immutable contract, amendment, or renewal evidence record enforcing prevEvidenceId chaining. */
    function saveEvidence(
        ContractEvidenceInput memory input,
        address submitter
    ) external onlyLogicOrOwner returns (bool) {
        require(bytes(input.evidenceId).length > 0, "ContractEvidenceStorage: empty evidenceId");
        require(input.orgId > 0, "ContractEvidenceStorage: invalid orgId");
        require(bytes(input.contractNo).length > 0, "ContractEvidenceStorage: empty contractNo");
        require(_isLowerHexSha256(input.fileHash), "ContractEvidenceStorage: invalid lowercase SHA-256 hex");
        if (bytes(input.templateHash).length > 0) {
            require(
                _isLowerHexSha256(input.templateHash),
                "ContractEvidenceStorage: invalid lowercase template SHA-256 hex"
            );
        }

        // Enforce global uniqueness for evidenceId and fileHash across template and contract ledgers
        require(
            !_evidenceById[input.evidenceId].exists && _templateKeyByEvidenceId[input.evidenceId] == bytes32(0),
            "ContractEvidenceStorage: evidenceId duplicate"
        );
        require(
            bytes(_evidenceIdByFileHash[input.fileHash]).length == 0
                && _templateKeyByFileHash[input.fileHash] == bytes32(0),
            "ContractEvidenceStorage: fileHash already anchored"
        );

        // Enforce append-only recordType and prevEvidenceId hash-chain rule
        _validateRecordChain(input.contractNo, input.recordType, input.prevEvidenceId);

        ContractEvidenceRecord storage rec = _evidenceById[input.evidenceId];
        rec.evidenceId        = input.evidenceId;
        rec.orgId             = input.orgId;
        rec.contractNo        = input.contractNo;
        rec.templateCode      = input.templateCode;
        rec.templateVersionNo = input.templateVersionNo;
        rec.templateHash      = input.templateHash;
        rec.fileHash          = input.fileHash;
        rec.versionNo         = input.versionNo;
        rec.recordType        = input.recordType;
        rec.prevEvidenceId    = input.prevEvidenceId;
        rec.signerSummary     = input.signerSummary;
        rec.anchoredTimestamp = block.timestamp;
        rec.submitter         = submitter;
        rec.exists            = true;

        _evidenceIdsByContractNo[input.contractNo].push(input.evidenceId);
        _latestEvidenceIdByContractNo[input.contractNo] = input.evidenceId;
        _evidenceIdByFileHash[input.fileHash]           = input.evidenceId;
        _totalCount += 1;
        return true;
    }

    /** Check whether at least one evidence record exists for the given contract number. */
    function existsByContractNo(string memory contractNo) external view returns (bool) {
        return _evidenceIdsByContractNo[contractNo].length > 0;
    }

    /** Retrieve anchored template version evidence by organization, template code, and version number. */
    function getTemplateEvidence(
        uint256 orgId,
        string memory templateCode,
        uint256 versionNo
    ) external view returns (TemplateEvidenceRecord memory) {
        bytes32 templateKey = _buildTemplateKey(orgId, templateCode, versionNo);
        return _templateByKey[templateKey];
    }

    /** Retrieve a single contract evidence record by globally unique evidenceId. */
    function getEvidenceById(string memory evidenceId)
        external
        view
        returns (ContractEvidenceRecord memory)
    {
        return _evidenceById[evidenceId];
    }

    /** Retrieve the latest contract evidence record for a business contract number. */
    function getEvidenceByContractNo(string memory contractNo)
        external
        view
        returns (ContractEvidenceRecord memory)
    {
        string memory latestId = _latestEvidenceIdByContractNo[contractNo];
        if (bytes(latestId).length == 0) {
            ContractEvidenceRecord memory emptyRecord;
            return emptyRecord;
        }
        return _evidenceById[latestId];
    }

    /** Return ordered append-only evidence ID history for a contract number. */
    function getContractEvidenceHistory(string memory contractNo)
        external
        view
        returns (string[] memory)
    {
        return _evidenceIdsByContractNo[contractNo];
    }

    /** Resolve contract evidenceId indexed by lowercase SHA-256 file hash. */
    function getEvidenceIdByFileHash(string memory fileHash) external view returns (string memory) {
        return _evidenceIdByFileHash[fileHash];
    }

    /** Return total count of anchored contract and amendment evidence records. */
    function totalCount() external view returns (uint256) {
        return _totalCount;
    }

    /** Return total count of anchored template version evidence records. */
    function totalTemplateCount() external view returns (uint256) {
        return _totalTemplateCount;
    }

    /** Validate recordType and prevEvidenceId linkage against existing contract history. */
    function _validateRecordChain(
        string memory contractNo,
        string memory recordType,
        string memory prevEvidenceId
    ) internal view {
        uint256 historyLength = _evidenceIdsByContractNo[contractNo].length;
        if (_stringsEqual(recordType, "ORIGINAL")) {
            require(historyLength == 0, "ContractEvidenceStorage: original contract already anchored");
            require(bytes(prevEvidenceId).length == 0, "ContractEvidenceStorage: original prevEvidenceId must be empty");
            return;
        }

        require(
            _stringsEqual(recordType, "AMENDMENT") || _stringsEqual(recordType, "RENEWAL"),
            "ContractEvidenceStorage: invalid recordType"
        );
        require(historyLength > 0, "ContractEvidenceStorage: base evidence missing for amendment/renewal");
        require(bytes(prevEvidenceId).length > 0, "ContractEvidenceStorage: prevEvidenceId required");

        string memory latestId = _latestEvidenceIdByContractNo[contractNo];
        require(
            _stringsEqual(prevEvidenceId, latestId),
            "ContractEvidenceStorage: prevEvidenceId does not match latest evidence"
        );
    }

    /** Compute composite mapping key for a tenant template version. */
    function _buildTemplateKey(
        uint256 orgId,
        string memory templateCode,
        uint256 versionNo
    ) internal pure returns (bytes32) {
        return keccak256(abi.encodePacked(orgId, "|", templateCode, "|", versionNo));
    }

    /** Compare two memory strings via keccak256 digest equality. */
    function _stringsEqual(string memory left, string memory right) internal pure returns (bool) {
        return keccak256(abi.encodePacked(left)) == keccak256(abi.encodePacked(right));
    }

    /** Verify that a string is a 64-character lowercase hexadecimal SHA-256 digest. */
    function _isLowerHexSha256(string memory value) internal pure returns (bool) {
        bytes memory raw = bytes(value);
        if (raw.length != 64) {
            return false;
        }
        for (uint256 i = 0; i < 64; i++) {
            bytes1 ch = raw[i];
            bool isDigit = (ch >= 0x30 && ch <= 0x39);
            bool isLowerHex = (ch >= 0x61 && ch <= 0x66);
            if (!isDigit && !isLowerHex) {
                return false;
            }
        }
        return true;
    }
}
